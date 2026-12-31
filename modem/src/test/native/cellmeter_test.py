#!/usr/bin/env python3
"""Runs cellmeter.c against a pretended modem over a real QRTR socket (Linux with the qrtr module).

    python3 modem/src/test/native/cellmeter_test.py
"""
import os
import shutil
import socket
import struct
import subprocess
import tempfile
import threading
import time
import unittest

SOURCE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../main/native/cellmeter.c")
CTRL = 0xFFFFFFFE
BIND, CELLS, SIGNAL = 0x45, 0x43, 0x4F


def tlv(kind, value):
    return struct.pack("<BH", kind, len(value)) + value


class Modem:
    """Answers the two questions; [errors] maps a message to the error it gives."""

    def __init__(self, errors=None, silent=False):
        self.errors, self.silent, self.log = errors or {}, silent, []
        self.sock = socket.socket(socket.AF_QIPCRTR, socket.SOCK_DGRAM)
        self.announce(4)
        self.sock.settimeout(0.1)
        self.running = True
        self.thread = threading.Thread(target=self.run)
        self.thread.start()

    def announce(self, command):
        node, port = self.sock.getsockname()
        self.sock.sendto(struct.pack("<5I", command, 3, 1, node, port), (node, CTRL))

    def close(self):
        self.running = False
        self.thread.join()
        self.announce(5)
        self.sock.close()

    def run(self):
        while self.running:
            try:
                data, sender = self.sock.recvfrom(9000)
            except (socket.timeout, OSError):
                continue
            if sender[1] == CTRL or len(data) < 7:
                continue
            _, transaction, message, _ = struct.unpack_from("<BHHH", data)
            self.log.append((time.monotonic(), message, data[7:]))
            if self.silent:
                continue
            error = self.errors.get(message, 0)
            body = tlv(2, struct.pack("<HH", 1 if error else 0, error))
            if not error and message == CELLS:
                body += tlv(0x2E, struct.pack("<I", 640000))
            if not error and message == SIGNAL:
                body += tlv(0x14, struct.pack("<bbhh", -60, -11, -97, 124))
            self.sock.sendto(struct.pack("<BHHH", 2, transaction, message, len(body)) + body, sender)


class CellMeterTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.folder = tempfile.mkdtemp()
        cls.program = os.path.join(cls.folder, "cellmeter")
        subprocess.run(["cc", "-std=c11", "-D_GNU_SOURCE", "-Wall", "-Wextra", "-Werror", "-o", cls.program, SOURCE], check=True)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.folder)

    def modem(self, **options):
        modem = Modem(**options)
        self.addCleanup(modem.close)
        return modem

    def start(self, *arguments):
        process = subprocess.Popen([self.program, *arguments], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
        self.addCleanup(process.wait)
        self.addCleanup(process.stdout.close)
        self.addCleanup(process.kill)
        return process

    def test_reads_again_and_again_and_changes_nothing(self):
        modem = self.modem()
        process = self.start("1", "250")
        lines = [process.stdout.readline().split() for _ in range(9)]
        self.assertEqual([line[0] for line in lines], ["0045"] + ["0043", "004f"] * 4)
        self.assertTrue(all(line[1] == "0" for line in lines))
        self.assertIn("2e040000c40900", lines[1][3])
        self.assertIn("140600c4f59fff7c00", lines[2][3])
        self.assertEqual(modem.log[0][2], tlv(1, b"\x01"))
        self.assertEqual({message for _, message, _ in modem.log}, {BIND, CELLS, SIGNAL})
        self.assertTrue(all(not body for _, message, body in modem.log if message != BIND))
        asked = [at for at, message, _ in modem.log if message == CELLS]
        for a, b in zip(asked, asked[1:]):
            self.assertAlmostEqual(b - a, 0.25, delta=0.08)

    def test_ends_when_nobody_listens(self):
        self.modem()
        process = self.start("0", "200")
        process.stdout.readline()
        process.stdout.close()
        process.wait(timeout=2)

    def test_goes_on_without_service_but_not_with_a_modem_that_cannot_tell(self):
        modem = self.modem(errors={CELLS: 0x4A})
        process = self.start("0", "200")
        self.assertEqual([process.stdout.readline().split()[0] for _ in range(5)], ["0045", "0043", "004f", "0043", "004f"])
        process.kill()
        modem.errors = {CELLS: 0x47}
        self.assertEqual(self.start("0", "200").wait(timeout=2), 1)

    def test_second_sim_is_never_answered_with_the_first(self):
        self.modem(errors={BIND: 0x30})
        self.assertEqual(self.start("1", "500").wait(timeout=2), 1)

    def test_refuses_other_arguments(self):
        for arguments in (["2", "500"], ["0", "50"], ["0", "x"], ["0"], []):
            self.assertEqual(self.start(*arguments).wait(timeout=2), 2)


if __name__ == "__main__":
    unittest.main()
