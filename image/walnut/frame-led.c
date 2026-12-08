#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

static const unsigned long LED = 0x40086d01UL;

/* Android init records these exit statuses even when stderr is unavailable. */
enum {
    START_SOCKET_ENV = 10,
    START_LISTEN,
    START_LED_OPEN,
    START_LED_IOCTL,
};

static long long millis(void) {
    struct timespec t;
    clock_gettime(CLOCK_BOOTTIME, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}

static int permitted(int peer) {
    struct ucred credentials;
    socklen_t length = sizeof(credentials);
    if (getsockopt(peer, SOL_SOCKET, SO_PEERCRED, &credentials, &length) < 0) return 0;
    FILE *packages = fopen("/data/system/packages.list", "re");
    if (!packages) return 0;
    char *line = NULL;
    size_t size = 0;
    int allowed = 0;
    while (getline(&line, &size, packages) >= 0) {
        char package[256];
        unsigned uid;
        if (sscanf(line, "%255s %u", package, &uid) == 2 && uid == credentials.uid
                && strcmp(package, "app.ruiz.framecontroller") == 0) {
            allowed = 1;
            break;
        }
    }
    free(line);
    fclose(packages);
    return allowed;
}

int main(void) {
    const char *socket_fd = getenv("ANDROID_SOCKET_frame_led");
    if (!socket_fd || *socket_fd < '0' || *socket_fd > '9') return START_SOCKET_ENV;
    char *end;
    errno = 0;
    long fd = strtol(socket_fd, &end, 10);
    if (errno || *end || fd > INT_MAX) return START_SOCKET_ENV;
    int server = (int)fd;
    if (listen(server, 4) < 0) return START_LISTEN;
    int led = open("/dev/as9061d", O_RDONLY | O_CLOEXEC);
    if (led < 0) return START_LED_OPEN;
    if (ioctl(led, LED, 0UL) < 0) {
        close(led);
        return START_LED_IOCTL;
    }
    long long until = 0;
    for (;;) {
        long long left = until ? until - millis() : -1;
        if (until && left <= 0) {
            ioctl(led, LED, 0UL);
            until = 0;
            continue;
        }
        struct pollfd poller = {server, POLLIN, 0};
        int ready = poll(&poller, 1, (int)left);
        if (ready < 0 && errno != EINTR) break;
        if (ready <= 0) continue;
        int peer = accept4(server, NULL, NULL, SOCK_CLOEXEC | SOCK_NONBLOCK);
        if (peer < 0) continue;
        unsigned char seconds = 0;
        struct pollfd request = {peer, POLLIN, 0};
        if (permitted(peer) && poll(&request, 1, 100) > 0
                && recv(peer, &seconds, 1, MSG_TRUNC) == 1 && seconds <= 60) {
            unsigned char ok = ioctl(led, LED, seconds ? 100UL : 0UL) == 0;
            if (ok) until = seconds ? millis() + seconds * 1000LL : 0;
            send(peer, &ok, 1, MSG_NOSIGNAL);
        }
        close(peer);
    }
    ioctl(led, LED, 0UL);
    close(led);
    return 1;
}
