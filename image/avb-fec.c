#define _POSIX_C_SOURCE 200809L
#include <fec.h>
#include <fcntl.h>
#include <inttypes.h>
#include <openssl/sha.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

enum { BLOCK = 4096, ROOTS = 2, DATA = 255 - ROOTS, TILE = 32 };

static void fail(const char *message)
{
    fprintf(stderr, "fec: %s\n", message);
    exit(1);
}

static uint64_t number(const char *s)
{
    if (!*s || strspn(s, "0123456789") != strlen(s))
        fail("invalid size");
    uint64_t n = strtoull(s, NULL, 10);
    if (!n || n > UINT32_MAX)
        fail("size outside supported range");
    return n;
}

static void little_endian(uint8_t *dst, uint64_t value, size_t bytes)
{
    for (size_t i = 0; i < bytes; i++, value >>= 8)
        dst[i] = value & 255;
}

int main(int argc, char **argv)
{
    if (argc == 5 && !strcmp(argv[1], "--print-fec-size") &&
        !strcmp(argv[3], "--roots") && number(argv[4]) == ROOTS) {
        printf("%" PRIu64 "\n", ((number(argv[2]) + DATA * BLOCK - 1) /
                                (DATA * BLOCK)) * ROOTS * BLOCK + BLOCK);
        return 0;
    }

    int verify = argc == 5 && !strcmp(argv[1], "--verify");
    if (!verify && (argc != 6 || strcmp(argv[1], "--encode") ||
                    strcmp(argv[2], "--roots") || number(argv[3]) != ROOTS))
        fail("expected avbtool's two-root FEC command or --verify IMAGE OFFSET SIZE");

    int fd = open(argv[verify ? 2 : 4], O_RDONLY);
    struct stat st;
    if (fd < 0 || fstat(fd, &st) || st.st_size <= 0 || st.st_size > UINT32_MAX)
        fail("cannot open a raw image up to 4 GiB");
    size_t length = verify ? number(argv[3]) : (size_t)st.st_size;
    size_t stride = ((length + DATA * BLOCK - 1) / (DATA * BLOCK)) * BLOCK;
    size_t parity_size = stride * ROOTS;
    if (length % BLOCK || (verify && (number(argv[4]) != parity_size ||
                                     length + parity_size > (size_t)st.st_size)))
        fail("invalid image or FEC extent");

    const uint8_t *input = mmap(NULL, verify ? length + parity_size : length,
                                PROT_READ, MAP_PRIVATE, fd, 0);
    uint8_t *parity = malloc(parity_size);
    void *rs = init_rs_char(8, 0x11d, 0, 1, ROOTS, 0);
    if (input == MAP_FAILED || !parity || !rs)
        fail("cannot allocate encoder");

    // Android dm-verity interleaves symbols across equally sized image slices.
    for (size_t pos = 0; pos < stride; pos += TILE) {
        uint8_t words[TILE][DATA];
        for (size_t slice = 0; slice < DATA; slice++) {
            size_t offset = slice * stride + pos;
            for (size_t i = 0; i < TILE; i++)
                words[i][slice] = offset + i < length ? input[offset + i] : 0;
        }
        for (size_t i = 0; i < TILE; i++)
            encode_rs_char(rs, words[i], parity + (pos + i) * ROOTS);
    }

    if (verify) {
        if (memcmp(input + length, parity, parity_size))
            fail("stored FEC differs from regenerated parity");
        printf("FEC: verified all %zu parity bytes\n", parity_size);
    } else {
        // avbtool reads the packed Android FEC header from the final 60 bytes.
        enum { HEADER = 60 };
        uint8_t block[BLOCK] = {0};
        little_endian(block, 0xfecfecfe, 4);
        little_endian(block + 8, HEADER, 4);
        little_endian(block + 12, ROOTS, 4);
        little_endian(block + 16, parity_size, 4);
        little_endian(block + 20, length, 8);
        if (!SHA256(parity, parity_size, block + 28))
            fail("cannot hash parity");
        memcpy(block + BLOCK - HEADER, block, HEADER);
        FILE *out = fopen(argv[5], "wb");
        if (!out || fwrite(parity, 1, parity_size, out) != parity_size ||
            fwrite(block, 1, BLOCK, out) != BLOCK || fclose(out))
            fail("cannot write encoded FEC");
    }
    free_rs_char(rs);
    free(parity);
    munmap((void *)input, verify ? length + parity_size : length);
    close(fd);
    return 0;
}
