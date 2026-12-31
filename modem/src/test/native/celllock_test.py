#!/usr/bin/env python3
"""Runs celllock.c and celllock.sh against a pretended modem over a real QRTR socket (Linux with the qrtr module).

    python3 modem/src/test/native/celllock_test.py
"""
import os
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time
import unittest

MAIN = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../main")
SOURCE, SCRIPT = os.path.join(MAIN, "native/celllock.c"), os.path.join(MAIN, "assets/celllock.sh")
CTRL = 0xFFFFFFFE
BIND, LTE_GET, LTE_SET, NR_SET, NR_GET, LTE_GET_LONG = 0x45, 0xD7, 0xD8, 0x10E, 0x10F, 0x15A
INVALID, INCOMPATIBLE = 0x47, 0x5A


def tlv(kind, value):
    return struct.pack("<BH", kind, len(value)) + value


def tlvs(data):
    out = {}
    while data:
        kind, size = struct.unpack_from("<BH", data)
        out[kind] = data[3:3 + size]
        data = data[3 + size:]
    return out


class Modem:
    """Answers like a modem; [refuse] maps a message to the errors it gives, one per request."""

    def __init__(self, refuse=None, short=False, no_nr=False, silent=False, forget=False):
        self.refuse, self.short, self.no_nr, self.silent, self.forget = refuse or {}, short, no_nr, silent, forget
        self.lte, self.nr, self.sims, self.log = b"\0", struct.pack("<I", 2), [], []
        self.nr_value = {}
        self.sock = socket.socket(socket.AF_QIPCRTR, socket.SOCK_DGRAM)
        self.node = self.sock.getsockname()[0]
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
                data, sender = self.sock.recvfrom(8192)
            except (TimeoutError, OSError):
                continue
            if sender[1] == CTRL or self.silent:
                continue
            _, number, message, _ = struct.unpack_from("<BHHH", data)
            error, body = self.answer(message, tlvs(data[7:]))
            # What does not concern the request must not be taken for its answer.
            self.sock.sendto(struct.pack("<BHHH", 4, 0, message, 0), sender)
            self.sock.sendto(struct.pack("<BHHH", 2, number + 9, message, 7) + tlv(2, struct.pack("<HH", 1, 1)), sender)
            body = tlv(2, struct.pack("<HH", 1 if error else 0, error)) + body
            self.sock.sendto(struct.pack("<BHHH", 2, number, message, len(body)) + body, sender)

    def answer(self, message, values):
        self.log.append(message)
        errors = self.refuse.get(message)
        if errors:
            error = errors.pop(0)
            if error:
                return error, b""
        if message == BIND:
            self.sims.append(values[1][0])
            return 0, b""
        if message == LTE_SET:
            assert values[0x10] == b"\1"
            if not self.forget:
                self.lte = values[1]
            return 0, b""
        if message == LTE_GET_LONG:
            return (INVALID, b"") if self.short else (0, tlv(0x10, self.lte))
        if message == LTE_GET:
            cells = [struct.unpack_from("<HI", self.lte, 1 + 6 * i) for i in range(self.lte[0])]
            return 0, tlv(0x10, bytes([len(cells)]) + b"".join(struct.pack("<HH", p, c & 0xFFFF) for p, c in cells))
        if self.no_nr:
            return INVALID, b""
        if message == NR_SET:
            if values[1] == self.nr:
                return 0x30, b""
            self.nr, self.nr_value = values[1], {k: v for k, v in values.items() if k != 1}
            return 0, b""
        if message == NR_GET:
            return 0, tlv(0x10, self.nr) + b"".join(tlv(k + 1, v) for k, v in self.nr_value.items())
        raise AssertionError(hex(message))


def lte(*cells):
    value = bytes([len(cells)]) + b"".join(struct.pack("<HI", pci, channel) for channel, pci in cells)
    return (tlv(1, value) + tlv(0x10, b"\1")).hex()


NR = (tlv(1, struct.pack("<I", 0)) + tlv(0x10, struct.pack("<HII", 236, 0, 426970) + b"\1" + bytes(63))).hex()
NO_CELLS = b"\0"
UNLOCKED = struct.pack("<I", 2)


class CellLock(unittest.TestCase):
    def modem(self, **how):
        modem = Modem(**how)
        self.addCleanup(modem.close)
        return modem

    def run_tool(self, *args):
        done = subprocess.run([TOOL, *args], capture_output=True, text=True, timeout=30)
        return done.returncode, done.stdout

    def test_locks_several_cells_on_different_channels(self):
        m = self.modem()
        code, out = self.run_tool("lock", "1", lte((1300, 236), (1300, 237), (71000, 12)), NR)
        self.assertEqual(code, 0, out)
        self.assertEqual(m.lte, struct.pack("<BHIHIHI", 3, 236, 1300, 237, 1300, 12, 71000))
        self.assertEqual((m.nr, m.sims), (struct.pack("<I", 0), [1]))
        code, out = self.run_tool("unlock", "1")
        self.assertEqual((code, m.lte, m.nr), (0, NO_CELLS, UNLOCKED), out)

    def test_new_lock_replaces_the_old_one(self):
        m = self.modem()
        self.run_tool("lock", "0", lte((1300, 1)), NR)
        code, _ = self.run_tool("lock", "0", lte((1300, 2)), "-")
        self.assertEqual((code, m.lte, m.nr), (0, struct.pack("<BHI", 1, 2, 1300), UNLOCKED))

    def test_half_a_lock_is_taken_back(self):
        m = self.modem(refuse={NR_SET: [0x30]})
        code, out = self.run_tool("lock", "0", lte((1300, 236)), NR)
        self.assertEqual((code, m.lte, m.nr), (1, NO_CELLS, UNLOCKED), out)
        self.assertIn("undo", out)

    def test_a_lock_the_modem_only_pretends_to_take_is_a_refusal(self):
        self.modem(forget=True)
        self.assertEqual(self.run_tool("lock", "0", lte((1300, 236)), "-")[0], 1)

    def test_says_when_lte_must_be_off(self):
        m = self.modem(refuse={LTE_SET: [INCOMPATIBLE]})
        self.assertEqual(self.run_tool("lock", "0", lte((1300, 236)), "-")[0], 3)
        self.assertEqual(m.lte, NO_CELLS)

    def test_unlock_reports_that_the_lock_stayed(self):
        m = self.modem()
        self.run_tool("lock", "0", lte((1300, 236)), "-")
        m.refuse[LTE_SET] = [INCOMPATIBLE]
        self.assertEqual(self.run_tool("unlock", "0")[0], 3)

    def test_older_modem_and_modem_without_5g(self):
        m = self.modem(short=True, no_nr=True)
        code, out = self.run_tool("lock", "0", lte((1300, 236)), "-")
        self.assertEqual(code, 0, out)
        self.assertEqual(self.run_tool("unlock", "0")[0], 0)
        self.assertEqual(m.lte, NO_CELLS)
        self.assertEqual(self.run_tool("lock", "0", "-", NR)[0], 1)

    def test_nothing_is_sent_when_the_sim_cannot_be_chosen(self):
        m = self.modem(refuse={BIND: [0x30]})
        self.assertEqual(self.run_tool("lock", "1", lte((1300, 236)), "-")[0], 1)
        self.assertEqual(m.log, [BIND])

    def test_only_known_commands(self):
        m = self.modem()
        for args in (["lock", "0", "-", "-"], ["lock", "0", "0g", "-"], ["lock", "0", "123", "-"], ["lock", "2", "00", "-"], ["send", "0"], ["read"], []):
            self.assertEqual(self.run_tool(*args)[0], 2, args)
        self.assertFalse({LTE_SET, NR_SET} & set(m.log))

    def test_reading_changes_nothing(self):
        m = self.modem()
        self.assertEqual(self.run_tool("read", "0")[0], 0)
        self.assertFalse({LTE_SET, NR_SET} & set(m.log))

    def test_no_modem_and_a_silent_one(self):
        self.assertEqual(self.run_tool("read", "0")[0], 4)
        self.modem(silent=True)
        self.assertEqual(self.run_tool("read", "0")[0], 5)


class Script(CellLock):
    """celllock.sh with pretended Android commands; a second lasts a twentieth of one."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name
        self.trial = os.path.join(self.folder, "trial")
        self.calls = os.path.join(self.folder, "calls")
        for name, body in {
            "sleep": f'exec {SLEEP} "$(echo "$1" | awk \'{{print $1 / 20}}\')"',
            "settings": f'if [ "$1" = get ]; then cat {self.folder}/mode 2>/dev/null || echo 0; else echo "$*" >> {self.calls}; fi',
            "cmd": f'echo "$*" >> {self.calls}; [ ! -e {self.folder}/old ]',
            "am": f'echo "$*" >> {self.calls}',
        }.items():
            path = os.path.join(self.folder, name)
            with open(path, "w") as f:
                f.write("#!/bin/sh\n" + body + "\n")
            os.chmod(path, 0o755)

    def run_tool(self, action="", *args):
        path = {**os.environ, "PATH": self.folder + ":" + os.environ["PATH"]}
        if action == "lock":
            self.write("trial", self.id())
            args = (*args, self.trial, self.id(), "20")
            # Its guard must not meet the modem of the next test.
            self.addCleanup(time.sleep, 1.2)
        done = subprocess.run([SHELL, SCRIPT, action, TOOL, *args], capture_output=True, text=True, timeout=30, env=path)
        return done.returncode, done.stdout

    def write(self, name, text):
        with open(os.path.join(self.folder, name), "w") as f:
            f.write(text)

    def called(self):
        if not os.path.exists(self.calls):
            return []
        with open(self.calls) as f:
            return f.read().splitlines()

    def test_lock_is_taken_off_unless_kept(self):
        m = self.modem()
        self.assertEqual(self.run_tool("lock", "0", lte((1300, 236)), NR)[0], 0)
        self.assertNotEqual(m.lte, NO_CELLS)
        time.sleep(1.5)
        self.assertEqual((m.lte, m.nr), (NO_CELLS, UNLOCKED))

    def test_kept_lock_stays(self):
        m = self.modem()
        self.run_tool("lock", "0", lte((1300, 236)), "-")
        self.write("trial", "kept")
        time.sleep(1.5)
        self.assertNotEqual(m.lte, NO_CELLS)

    def test_newer_lock_is_not_taken_off_by_the_guard_of_the_older(self):
        m = self.modem()
        self.run_tool("lock", "0", lte((1300, 1)), "-")
        time.sleep(0.7)
        self.write("trial", "newer")
        m.lte = struct.pack("<BHI", 1, 2, 1300)
        time.sleep(0.8)
        self.assertNotEqual(m.lte, NO_CELLS)

    def test_lock_is_taken_off_when_the_file_is_gone(self):
        m = self.modem()
        self.run_tool("lock", "0", lte((1300, 1)), "-")
        os.remove(self.trial)
        time.sleep(1.5)
        self.assertEqual(m.lte, NO_CELLS)

    def test_says_when_lte_must_be_off(self):
        """Here the script puts airplane mode on and off again."""
        m = self.modem(refuse={LTE_SET: [INCOMPATIBLE, INCOMPATIBLE]})
        self.assertEqual(self.run_tool("lock", "0", lte((1300, 236)), "-")[0], 0)
        self.assertNotEqual(m.lte, NO_CELLS)
        self.assertEqual(self.called(), ["connectivity airplane-mode enable", "connectivity airplane-mode disable"])

    def test_unlock_reports_that_the_lock_stayed(self):
        m = self.modem()
        self.run_tool("lock", "0", lte((1300, 236)), "-")
        self.write("trial", "kept")
        m.refuse[LTE_SET] = [INCOMPATIBLE] * 9
        self.assertEqual(self.run_tool("unlock", "0")[0], 3)
        self.assertEqual(self.called()[-1], "connectivity airplane-mode disable")

    def test_airplane_mode_of_the_user_stays(self):
        self.modem(refuse={LTE_SET: [INCOMPATIBLE] * 9})
        self.write("mode", "1")
        self.assertEqual(self.run_tool("lock", "0", lte((1300, 236)), "-")[0], 3)
        self.assertEqual(self.called(), [])

    def test_airplane_mode_on_older_android(self):
        self.write("old", "")
        self.modem(refuse={LTE_SET: [INCOMPATIBLE]})
        self.assertEqual(self.run_tool("lock", "0", lte((1300, 236)), "-")[0], 0)
        self.assertEqual([c for c in self.called() if c.startswith("put")], ["put global airplane_mode_on 1", "put global airplane_mode_on 0"])


if __name__ == "__main__":
    SHELL, SLEEP = os.environ.get("SHELL_UNDER_TEST", "sh"), shutil.which("sleep")
    with tempfile.TemporaryDirectory() as folder:
        TOOL = os.path.join(folder, "celllock")
        subprocess.run(["cc", "-std=c11", "-D_GNU_SOURCE", "-Wall", "-Wextra", "-Werror", "-O2", "-fsanitize=address,undefined", "-o", TOOL, SOURCE], check=True)
        result = unittest.main(exit=False).result
    sys.exit(not result.wasSuccessful())
