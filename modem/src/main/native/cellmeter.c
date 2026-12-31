/*
 * Reads the signal of a Qualcomm modem's cells to a tenth of a decibel, over and over. Run as root by BTMap.
 *
 *   cellmeter <sim> <milliseconds>
 *
 * <sim> is 0 or 1, <milliseconds> the time from one reading to the next. It ends when nobody reads its
 * output any more.
 *
 * It only asks: where the phone is (cells with their signal) and how strong the signal is. Besides
 * choosing the SIM its questions are about, this program has no way to change anything in the modem.
 */
#include "qmi.h"

enum { GET_CELL_LOCATION_INFO = 0x0043, GET_SIGNAL_INFO = 0x004F };
enum { ERROR_INVALID_COMMAND = 0x47, ERROR_NOT_SUPPORTED = 0x5E };

int main(int argc, char **argv) {
    static struct answer a;
    char *end;
    int code;
    setvbuf(stdout, NULL, _IOLBF, 0);
    if (argc != 3 || (strcmp(argv[1], "0") && strcmp(argv[1], "1"))) return USAGE;
    long period = strtol(argv[2], &end, 10);
    if (*end || period < 200 || period > 60000) return USAGE;
    if ((code = find_modem()) != DONE) return code;

    /* It holds for this program's questions only. Without it they are about the first SIM. */
    uint8_t subscription[] = {0x01, 1, 0, (uint8_t)(argv[1][0] - '0')};
    if ((code = ask(BIND_SUBSCRIPTION, subscription, sizeof subscription, &a)) != DONE) return code;
    if (a.result != 0 && argv[1][0] != '0') return REFUSED;

    for (long long next = now_ms();;) {
        if ((code = ask(GET_CELL_LOCATION_INFO, NULL, 0, &a)) != DONE) return code;
        /* Other refusals pass: without service there is nothing to tell. */
        if (a.result != 0 && (a.error == ERROR_INVALID_COMMAND || a.error == ERROR_NOT_SUPPORTED)) return REFUSED;
        if ((code = ask(GET_SIGNAL_INFO, NULL, 0, &a)) != DONE) return code;
        if (ferror(stdout)) return DONE;
        next += period;
        long long left = next - now_ms();
        if (left > 0) usleep((useconds_t)left * 1000);
        else next = now_ms(); /* a slow modem is not asked in a rush afterwards */
    }
}
