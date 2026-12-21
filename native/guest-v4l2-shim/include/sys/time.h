#ifndef PNIX_FAKE_SYS_TIME_H
#define PNIX_FAKE_SYS_TIME_H
struct timeval {
    long tv_sec;
    long tv_usec;
};
struct timespec {
    long tv_sec;
    long tv_nsec;
};
#endif
