/*
 * Holds a Qualcomm modem to chosen cells, or lets it go again. Run as root by BTMap.
 *
 *   read <sim>              what the modem is held to now
 *   lock <sim> <lte> <nr>   hold it to these cells and nothing else; "-" for no lock in 4G or in 5G
 *   unlock <sim>            let it use every cell
 *
 * <sim> is 0 or 1. <lte> and <nr> are the lists in hex, as CellLock.kt writes them.
 *
 * It talks to the modem's network service (NAS) by QMI over a QRTR socket. These are the modem's own
 * commands for this: no file of the modem (EFS) and no NV item is opened, and this program has no way
 * to send any other command. Every answer is printed as "<message> <result> <error> <TLVs in hex>".
 *
 * A lock that is only half accepted is taken back, so the modem is held either to all that was asked
 * for or to nothing.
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

/* Exit codes, read by CellLock.kt and by the shell script around this program. */
enum { DONE = 0, REFUSED = 1, USAGE = 2, LTE_IN_USE = 3, NO_MODEM = 4, NO_ANSWER = 5 };

enum { SERVICE_NAS = 3 };
enum {
    BIND_SUBSCRIPTION = 0x0045,
    LTE_CELLS_GET = 0x00D7,
    LTE_CELLS_SET = 0x00D8,
    NR_CELLS_SET = 0x010E,
    NR_CELLS_GET = 0x010F,
    LTE_CELLS_GET_LONG = 0x015A, /* the same with 32-bit channel numbers, newer modems only */
};
enum { TLV_RESULT = 0x02, NR_UNLOCKED = 2 };
enum { ERROR_NO_EFFECT = 0x1A, ERROR_INCOMPATIBLE_STATE = 0x5A };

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

/* A request that changes something: DONE only when the modem took it. */
static int change(unsigned message, const uint8_t *tlvs, size_t size) {
    static struct answer a;
    int code = ask(message, tlvs, size, &a);
    if (code != DONE) return code;
    if (a.result == 0 || a.error == ERROR_NO_EFFECT) return DONE;
    return a.error == ERROR_INCOMPATIBLE_STATE ? LTE_IN_USE : REFUSED;
}

static const uint8_t *find(const struct answer *a, uint8_t id, size_t least) {
    if (a->result != 0) return NULL;
    for (size_t i = 0; i + 3 <= a->size;) {
        size_t length = u16(a->data + i + 1);
        if (i + 3 + length > a->size) return NULL;
        if (a->data[i] == id && length >= least) return a->data + i + 3;
        i += 3 + length;
    }
    return NULL;
}

/* Prints both locks. 1: something is locked, 0: nothing is, -1: the modem did not say. */
static int report(int *lte, int *nr) {
    static struct answer a;
    const uint8_t *value;
    *lte = *nr = -1;
    if (ask(LTE_CELLS_GET_LONG, NULL, 0, &a) != DONE || a.result != 0)
        if (ask(LTE_CELLS_GET, NULL, 0, &a) != DONE) return NO_ANSWER;
    if (a.result == 0) *lte = (value = find(&a, 0x10, 1)) != NULL && value[0] != 0;
    if (ask(NR_CELLS_GET, NULL, 0, &a) != DONE) return NO_ANSWER;
    if (a.result == 0) *nr = (value = find(&a, 0x10, 4)) != NULL && value[0] != NR_UNLOCKED;
    return DONE;
}

static int unlock(void) {
    static const uint8_t no_lte[] = {0x01, 1, 0, 0, 0x10, 1, 0, 1}; /* no cells, at once */
    static const uint8_t no_nr[] = {0x01, 4, 0, NR_UNLOCKED, 0, 0, 0};
    int lte, nr, code = report(&lte, &nr), first = DONE;
    if (code != DONE) return code;
    /* Modems refuse to clear a lock that is not there, so that is not asked of them. */
    if (nr == 1) first = change(NR_CELLS_SET, no_nr, sizeof no_nr);
    if (lte != 0) {
        code = change(LTE_CELLS_SET, no_lte, sizeof no_lte);
        if (code != DONE && !(lte < 0 && code == REFUSED)) first = code;
    }
    if (first != DONE) return first;
    code = report(&lte, &nr);
    return code != DONE ? code : lte == 1 || nr == 1 ? REFUSED : DONE;
}

static int unhex(const char *text, uint8_t *out, size_t *size) {
    size_t n = strlen(text);
    *size = 0;
    if (!strcmp(text, "-")) return 1;
    if (!n || n % 2 || n / 2 > MAX_MESSAGE) return 0;
    for (size_t i = 0; i < n; i += 2) {
        char pair[3] = {text[i], text[i + 1], 0}, *end;
        out[(*size)++] = (uint8_t)strtoul(pair, &end, 16);
        if (*end) return 0;
    }
    return 1;
}

static int lock(const char *lte_hex, const char *nr_hex) {
    static uint8_t lte[MAX_MESSAGE], nr[MAX_MESSAGE];
    size_t lte_size, nr_size;
    int on_lte, on_nr, code;
    if (!unhex(lte_hex, lte, &lte_size) || !unhex(nr_hex, nr, &nr_size) || !(lte_size || nr_size)) return USAGE;

    code = unlock(); /* what was locked before does not mix with the new list */
    if (code == DONE && lte_size) code = change(LTE_CELLS_SET, lte, lte_size);
    if (code == DONE && nr_size) code = change(NR_CELLS_SET, nr, nr_size);
    if (code == DONE) code = report(&on_lte, &on_nr);
    if (code == DONE && ((lte_size && on_lte != 1) || (nr_size && on_nr != 1))) code = REFUSED;
    if (code != DONE) {
        printf("undo\n");
        unlock();
    }
    return code;
}

int main(int argc, char **argv) {
    int sim, code, lte, nr;
    setvbuf(stdout, NULL, _IOLBF, 0);
    if (argc < 3 || (strcmp(argv[2], "0") && strcmp(argv[2], "1"))) return USAGE;
    sim = argv[2][0] - '0';
    if ((code = find_modem()) != DONE) return code;

    /* Without this the modem takes a request to be about the first SIM. */
    uint8_t subscription[] = {0x01, 1, 0, (uint8_t)sim};
    code = change(BIND_SUBSCRIPTION, subscription, sizeof subscription);
    if (code != DONE && (sim > 0 || code == NO_ANSWER)) return code;

    if (!strcmp(argv[1], "read") && argc == 3) return report(&lte, &nr);
    if (!strcmp(argv[1], "unlock") && argc == 3) return unlock();
    if (!strcmp(argv[1], "lock") && argc == 5) return lock(argv[3], argv[4]);
    return USAGE;
}
