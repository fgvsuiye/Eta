#pragma once

#include <cerrno>
#include <chrono>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <fcntl.h>
#include <string>
#include <sys/syscall.h>
#include <unistd.h>
#include <vector>

namespace artseek {

struct FreezerStats {
    bool requested = false;
    bool complete = true;
    uint64_t enumerated = 0;
    uint64_t newThreads = 0;
    uint64_t alreadyStopped = 0;
    uint64_t lateStopped = 0;
    uint64_t exited = 0;
    uint64_t stateErrors = 0;
    uint64_t stopSignals = 0;
    uint64_t stopFailed = 0;
    uint64_t stopped = 0;
    uint64_t notStopped = 0;
    uint64_t resumeSignals = 0;
    uint64_t resumeFailed = 0;
    uint64_t vanished = 0;
    int lastErrno = 0;
    int64_t frozenMs = 0;

    void merge(const FreezerStats& other) {
        requested = requested || other.requested;
        complete = complete && other.complete;
        enumerated += other.enumerated;
        newThreads += other.newThreads;
        alreadyStopped += other.alreadyStopped;
        lateStopped += other.lateStopped;
        exited += other.exited;
        stateErrors += other.stateErrors;
        stopSignals += other.stopSignals;
        stopFailed += other.stopFailed;
        stopped += other.stopped;
        notStopped += other.notStopped;
        resumeSignals += other.resumeSignals;
        resumeFailed += other.resumeFailed;
        vanished += other.vanished;
        if (other.lastErrno != 0) lastErrno = other.lastErrno;
        frozenMs += other.frozenMs;
    }
};

// Signals are a transaction: snapshot every TID before the first SIGSTOP and
// resume only threads for which our own tgkill(SIGSTOP) succeeded. In
// particular, never issue a process-wide SIGCONT: that would destroy a stop
// which predated this request.
class ThreadFreezer {
public:
    ThreadFreezer(int pid, bool enable, int64_t* outFrozenMs = nullptr,
                  FreezerStats* outStats = nullptr)
        : pid_(pid), active_(enable), outMs_(outFrozenMs), outStats_(outStats) {
        stats_.requested = enable;
        if (!enable || pid <= 0) {
            stats_.complete = pid > 0 || !enable;
            if (!enable && outMs_) *outMs_ = 0;
            publish();
            return;
        }
        start_ = std::chrono::steady_clock::now();

        std::vector<int> initial;
        if (enumerate(initial)) {
            for (int tid : initial) observe(tid, true);
            signalPending();
        }

        // Catch a TID created while the first batch was being signalled. A TID
        // first observed as stopped is not claimed as ours: SIGCONT from any
        // owned TID releases a Linux group stop, while a pre-existing ptrace
        // stop remains intact.
        std::vector<int> second;
        if (enumerate(second)) {
            for (int tid : second) {
                if (known(tid)) continue;
                ++stats_.newThreads;
                tids_.push_back(tid);
                stats_.enumerated = tids_.size();
                observe(tid, false);
            }
            signalPending();
        }

        waitForOwnedThreads();
        publish();
    }

    ~ThreadFreezer() { release(); }

    ThreadFreezer(const ThreadFreezer&) = delete;
    ThreadFreezer& operator=(const ThreadFreezer&) = delete;

    bool complete() const { return stats_.complete; }
    const FreezerStats& stats() const { return stats_; }

    void release() {
        if (!active_) return;
        active_ = false;
        for (int tid : owned_) {
            if (::syscall(SYS_tgkill, pid_, tid, SIGCONT) == 0) {
                ++stats_.resumeSignals;
            } else {
                int e = errno;
                if (e == ESRCH) {
                    ++stats_.vanished;
                } else {
                    ++stats_.resumeFailed;
                    stats_.complete = false;
                    stats_.lastErrno = e;
                }
            }
        }
        stats_.frozenMs = std::chrono::duration_cast<std::chrono::milliseconds>(
                              std::chrono::steady_clock::now() - start_)
                              .count();
        publish();
    }

private:
    enum class TidState { kRunning, kStopped, kExited, kUnknown };

    bool enumerate(std::vector<int>& out) {
        std::string taskDir = "/proc/" + std::to_string(pid_) + "/task";
        DIR* dir = ::opendir(taskDir.c_str());
        if (!dir) {
            stats_.complete = false;
            stats_.lastErrno = errno;
            return false;
        }
        struct dirent* ent;
        while ((ent = ::readdir(dir)) != nullptr) {
            if (ent->d_name[0] < '0' || ent->d_name[0] > '9') continue;
            int tid = std::atoi(ent->d_name);
            if (tid > 0) out.push_back(tid);
        }
        ::closedir(dir);
        if (tids_.empty()) {
            tids_ = out;
            stats_.enumerated = tids_.size();
        }
        return true;
    }

    bool known(int tid) const {
        for (int existing : tids_) {
            if (existing == tid) return true;
        }
        return false;
    }

    void observe(int tid, bool initial) {
        int e = 0;
        switch (readState(tid, &e)) {
            case TidState::kRunning:
                pending_.push_back(tid);
                break;
            case TidState::kStopped:
                if (initial) ++stats_.alreadyStopped;
                else ++stats_.lateStopped;
                break;
            case TidState::kExited:
                ++stats_.exited;
                break;
            case TidState::kUnknown:
                ++stats_.stateErrors;
                stats_.complete = false;
                stats_.lastErrno = e;
                break;
        }
    }

    void signalPending() {
        std::vector<int> pending;
        pending.swap(pending_);
        for (int tid : pending) {
            if (::syscall(SYS_tgkill, pid_, tid, SIGSTOP) == 0) {
                ++stats_.stopSignals;
                owned_.push_back(tid);
            } else {
                int e = errno;
                if (e == ESRCH) {
                    ++stats_.vanished;
                } else {
                    ++stats_.stopFailed;
                    stats_.complete = false;
                    stats_.lastErrno = e;
                }
            }
        }
    }

    void waitForOwnedThreads() {
        // Bound the wait. A thread which has not reached a stopped state is
        // still owned and will receive SIGCONT, closing the late-stop race.
        for (int attempt = 0; attempt < 20; ++attempt) {
            bool allDone = true;
            for (int tid : owned_) {
                int e = 0;
                TidState state = readState(tid, &e);
                if (state == TidState::kRunning || state == TidState::kUnknown) {
                    allDone = false;
                    break;
                }
            }
            if (allDone) break;
            ::usleep(500);
        }
        for (int tid : owned_) {
            int e = 0;
            switch (readState(tid, &e)) {
                case TidState::kStopped:
                    ++stats_.stopped;
                    break;
                case TidState::kExited:
                    ++stats_.vanished;
                    break;
                case TidState::kRunning:
                    ++stats_.notStopped;
                    stats_.complete = false;
                    break;
                case TidState::kUnknown:
                    ++stats_.stateErrors;
                    stats_.complete = false;
                    stats_.lastErrno = e;
                    break;
            }
        }
    }

    TidState readState(int tid, int* error) const {
        if (error) *error = 0;
        char path[64];
        std::snprintf(path, sizeof(path), "/proc/%d/task/%d/stat", pid_, tid);
        int fd = ::open(path, O_RDONLY | O_CLOEXEC);
        if (fd < 0) {
            if (error) *error = errno;
            return errno == ENOENT ? TidState::kExited : TidState::kUnknown;
        }
        char buf[256];
        ssize_t n = ::read(fd, buf, sizeof(buf) - 1);
        int savedErrno = errno;
        ::close(fd);
        if (n <= 0) {
            if (error) *error = n < 0 ? savedErrno : EIO;
            return TidState::kUnknown;
        }
        buf[n] = '\0';
        const char* rp = std::strrchr(buf, ')');
        if (!rp || rp[1] != ' ' || rp[2] == '\0') {
            if (error) *error = EPROTO;
            return TidState::kUnknown;
        }
        char state = rp[2];
        if (state == 'T' || state == 't') return TidState::kStopped;
        if (state == 'Z' || state == 'X') return TidState::kExited;
        return TidState::kRunning;
    }

    void publish() {
        if (outMs_) *outMs_ = stats_.frozenMs;
        if (outStats_) *outStats_ = stats_;
    }

    int pid_;
    bool active_;
    int64_t* outMs_;
    FreezerStats* outStats_;
    FreezerStats stats_;
    std::vector<int> tids_;
    std::vector<int> pending_;
    std::vector<int> owned_;
    std::chrono::steady_clock::time_point start_;
};

}  // namespace artseek
