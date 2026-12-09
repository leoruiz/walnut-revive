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

/* APDS-9500 gesture/proximity sensor, switched as stock tsensor.default.so did. */
#define SENSOR "/sys/devices/platform/soc/11009000.i2c/i2c-0/0-0073/"
static const unsigned long SENSOR_PROXIMITY = 5;
static const unsigned long SENSOR_GESTURE = 6;
/* Proximity needs a lower LED current than gestures: at the kernel's 15 (or the
 * gesture 07) light reflected by the glass alone reads 0x65-0x69 (0x44), above NEAR,
 * so every watch woke the frame. At 02 the empty room reads 0x00-0x13, a person
 * walking past at most 0x24, a hand at 10-15 cm 0x42-0x60 and at 5 cm 0xA0 or more. */
static const char PROXIMITY_LED[] = "02";
static const char GESTURE_LED[] = "07";
static const unsigned NEAR = 0x40;
/* Reach-to-wake is a deliberate gesture: a hand held for about 1-2 seconds
 * (HOLD consecutive near samples) wakes the frame; a passing hand does not. */
static const int SAMPLE_MS = 1000;
static const int HOLD = 2;
/* The first readings after a mode switch can be stale. */
static const int SETTLE_MS = 500;
/* Requests: 0-60 lights the buttons for that many seconds; WATCH holds the
 * connection open until a hand is near (reply HAND) or the client closes it. */
enum { WATCH = 0xff, ARMED = 1, HAND = 2 };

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

/* The kernel resets the LED current to 0x0f on every mode change, so each mode
 * sets the current it needs afterwards. See docs/how-it-works.md. */
static int sensor_mode(int sensor, unsigned long mode, const char *current) {
    if (sensor < 0 || ioctl(sensor, mode, 1UL) != 0) return 0;
    int led = open(SENSOR "led_current", O_WRONLY | O_CLOEXEC);
    if (led >= 0) {
        (void)!write(led, current, 2);
        close(led);
    }
    return 1;
}

static void gesture_mode(int sensor) {
    sensor_mode(sensor, SENSOR_GESTURE, GESTURE_LED);
}

/* The raw proximity reading, or -1. */
static int proximity(void) {
    char text[512];
    int vip = open(SENSOR "showvip", O_RDONLY | O_CLOEXEC);
    if (vip < 0) return -1;
    ssize_t length = read(vip, text, sizeof(text) - 1);
    close(vip);
    if (length <= 0) return -1;
    text[length] = 0;
    char *raw = strstr(text, "ps_raw_data=");
    unsigned value;
    return raw && sscanf(raw, "ps_raw_data=%x", &value) == 1 ? (int)value : -1;
}

static void stop_watching(int sensor, int *watcher) {
    if (*watcher < 0) return;
    close(*watcher);
    *watcher = -1;
    gesture_mode(sensor);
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
    /* Without the sensor the buttons still light; watch requests are refused. */
    int sensor = open("/dev/apds_ps_dev", O_RDWR | O_CLOEXEC);
    gesture_mode(sensor);
    int watcher = -1;
    long long until = 0, sample = 0;
    int near = 0;
    for (;;) {
        long long now = millis();
        if (until && until <= now) {
            ioctl(led, LED, 0UL);
            until = 0;
        }
        if (watcher >= 0 && sample <= now) {
            near = proximity() >= (int)NEAR ? near + 1 : 0;
            if (near >= HOLD) {
                unsigned char hand = HAND;
                send(watcher, &hand, 1, MSG_NOSIGNAL);
                stop_watching(sensor, &watcher);
            } else {
                sample = now + SAMPLE_MS;
            }
        }
        long long next = until;
        if (watcher >= 0 && (!next || sample < next)) next = sample;
        long long left = next ? next - now : -1;
        if (left < 0 && next) left = 0;
        struct pollfd pollers[2] = {{server, POLLIN, 0}, {watcher, POLLIN, 0}};
        int ready = poll(pollers, watcher >= 0 ? 2 : 1, (int)left);
        if (ready < 0 && errno != EINTR) break;
        if (ready <= 0) continue;
        /* The client sends nothing more; any input or hangup ends the watch. */
        if (watcher >= 0 && pollers[1].revents) stop_watching(sensor, &watcher);
        if (!(pollers[0].revents & POLLIN)) continue;
        int peer = accept4(server, NULL, NULL, SOCK_CLOEXEC | SOCK_NONBLOCK);
        if (peer < 0) continue;
        unsigned char command = 0;
        struct pollfd request = {peer, POLLIN, 0};
        if (!permitted(peer) || poll(&request, 1, 100) <= 0
                || recv(peer, &command, 1, MSG_TRUNC) != 1) {
            close(peer);
        } else if (command == WATCH) {
            stop_watching(sensor, &watcher);
            unsigned char ok = sensor_mode(sensor, SENSOR_PROXIMITY, PROXIMITY_LED) ? ARMED : 0;
            send(peer, &ok, 1, MSG_NOSIGNAL);
            if (ok) {
                watcher = peer;
                near = 0;
                sample = millis() + SETTLE_MS;
            } else {
                close(peer);
                gesture_mode(sensor);
            }
        } else {
            unsigned char ok = command <= 60 && ioctl(led, LED, command ? 100UL : 0UL) == 0;
            if (ok) until = command ? millis() + command * 1000LL : 0;
            send(peer, &ok, 1, MSG_NOSIGNAL);
            close(peer);
        }
    }
    stop_watching(sensor, &watcher);
    ioctl(led, LED, 0UL);
    close(led);
    return 1;
}
