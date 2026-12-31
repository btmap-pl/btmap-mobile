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
#include "qmi.h"

enum {
    LTE_CELLS_GET = 0x00D7,
    LTE_CELLS_SET = 0x00D8,
    NR_CELLS_SET = 0x010E,
    NR_CELLS_GET = 0x010F,
    LTE_CELLS_GET_LONG = 0x015A, /* the same with 32-bit channel numbers, newer modems only */
};
enum { NR_UNLOCKED = 2 };
enum { ERROR_NO_EFFECT = 0x1A, ERROR_INCOMPATIBLE_STATE = 0x5A };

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
