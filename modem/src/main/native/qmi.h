/*
 * QMI requests to the network service (NAS) of a Qualcomm modem over a QRTR socket, for celllock.c and
 * cellmeter.c. Every answer is printed as "<message> <result> <error> <TLVs in hex>".
 */
#include <errno.h>
#include <linux/qrtr.h>
#include <poll.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#ifndef AF_QIPCRTR
#define AF_QIPCRTR 42
#endif

/* Exit codes, read by CellLock.kt and by the shell script around celllock. */
enum { DONE = 0, REFUSED = 1, USAGE = 2, LTE_IN_USE = 3, NO_MODEM = 4, NO_ANSWER = 5 };

enum { SERVICE_NAS = 3 };
enum { BIND_SUBSCRIPTION = 0x0045 };
enum { TLV_RESULT = 0x02 };

#define ANSWER_MS 5000
#define LOOKUP_MS 2000
#define MAX_MESSAGE 8192

static int sock = -1;
static struct sockaddr_qrtr modem;
static uint16_t transaction;

struct answer {
    int result; /* 0: accepted */
    int error;
    uint8_t data[MAX_MESSAGE];
    size_t size;
};

static long long now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}

static unsigned u16(const uint8_t *p) { return p[0] | p[1] << 8; }

/* The next packet and who sent it, or -1 when none comes until the deadline. */
static ssize_t receive(void *buffer, size_t size, struct sockaddr_qrtr *from, long long deadline) {
    for (;;) {
        long long left = deadline - now_ms();
        struct pollfd p = {.fd = sock, .events = POLLIN};
        if (left <= 0) return -1;
        if (poll(&p, 1, (int)left) <= 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        socklen_t length = sizeof *from;
        ssize_t n = recvfrom(sock, buffer, size, 0, (struct sockaddr *)from, &length);
        if (n >= 0) return n;
        if (errno != EINTR && errno != EAGAIN && errno != ENETRESET) return -1;
    }
}

/* Asks the phone's QMI name service where the modem's network service is. */
static int find_modem(void) {
    struct sockaddr_qrtr name = {0}, from;
    socklen_t length = sizeof name;
    struct qrtr_ctrl_pkt packet = {0};

    sock = socket(AF_QIPCRTR, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    if (sock < 0) return fprintf(stderr, "no QRTR socket: %s\n", strerror(errno)), NO_MODEM;
    if (getsockname(sock, (struct sockaddr *)&name, &length) < 0) return perror("QRTR address"), NO_MODEM;

    name.sq_family = AF_QIPCRTR;
    name.sq_port = QRTR_PORT_CTRL;
    packet.cmd = QRTR_TYPE_NEW_LOOKUP;
    packet.server.service = SERVICE_NAS;
    if (sendto(sock, &packet, sizeof packet, 0, (struct sockaddr *)&name, sizeof name) < 0)
        return perror("QRTR lookup"), NO_MODEM;

    long long deadline = now_ms() + LOOKUP_MS;
    for (;;) {
        ssize_t n = receive(&packet, sizeof packet, &from, deadline);
        if (n < 0) break;
        if (from.sq_port != QRTR_PORT_CTRL || n < (ssize_t)sizeof packet || packet.cmd != QRTR_TYPE_NEW_SERVER) continue;
        if (packet.server.service == 0) break; /* the end of the list */
        if (packet.server.service != SERVICE_NAS) continue;
        modem.sq_family = AF_QIPCRTR;
        modem.sq_node = packet.server.node;
        modem.sq_port = packet.server.port;
        return DONE;
    }
    return fprintf(stderr, "the modem's network service was not found\n"), NO_MODEM;
}

/* Sends one request and waits for its own answer. */
static int ask(unsigned message, const uint8_t *tlvs, size_t size, struct answer *a) {
    uint8_t request[7 + MAX_MESSAGE], reply[7 + MAX_MESSAGE];
    struct sockaddr_qrtr from;
    if (size > MAX_MESSAGE) return USAGE;

    transaction++;
    request[0] = 0; /* a request */
    request[1] = transaction & 0xFF;
    request[2] = transaction >> 8;
    request[3] = message & 0xFF;
    request[4] = message >> 8;
    request[5] = size & 0xFF;
    request[6] = size >> 8;
    if (size) memcpy(request + 7, tlvs, size);
    if (sendto(sock, request, 7 + size, 0, (struct sockaddr *)&modem, sizeof modem) < 0)
        return perror("QMI request"), NO_ANSWER;

    long long deadline = now_ms() + ANSWER_MS;
    for (;;) {
        ssize_t n = receive(reply, sizeof reply, &from, deadline);
        if (n < 0) return fprintf(stderr, "the modem did not answer %04x\n", message), NO_ANSWER;
        if (from.sq_node != modem.sq_node || from.sq_port != modem.sq_port) continue;
        if (n < 7 || reply[0] != 2 || u16(reply + 1) != transaction || u16(reply + 3) != message) continue;
        a->size = u16(reply + 5);
        if (a->size > (size_t)n - 7) a->size = (size_t)n - 7;
        memcpy(a->data, reply + 7, a->size);
        break;
    }

    a->result = a->error = -1;
    for (size_t i = 0; i + 3 <= a->size;) {
        size_t length = u16(a->data + i + 1);
        if (i + 3 + length > a->size) break;
        if (a->data[i] == TLV_RESULT && length >= 4) {
            a->result = u16(a->data + i + 3);
            a->error = u16(a->data + i + 5);
        }
        i += 3 + length;
    }
    printf("%04x %d %d ", message, a->result, a->error);
    for (size_t i = 0; i < a->size; i++) printf("%02x", a->data[i]);
    printf("\n");
    return DONE;
}
