#include "focus_policy.hpp"
#include "freezer.hpp"
#include "mem.hpp"

#include <array>
#include <cerrno>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>
#include <vector>

namespace {

int failures = 0;

#define CHECK(condition)                                                                     \
    do {                                                                                     \
        if (!(condition)) {                                                                  \
            std::fprintf(stderr, "FAIL %s:%d: %s\n", __FILE__, __LINE__, #condition);       \
            ++failures;                                                                      \
        }                                                                                    \
    } while (false)

char processState(pid_t pid) {
    std::string path = "/proc/" + std::to_string(pid) + "/stat";
    FILE* fp = std::fopen(path.c_str(), "re");
    if (!fp) return '?';
    std::array<char, 256> buf{};
    size_t n = std::fread(buf.data(), 1, buf.size() - 1, fp);
    std::fclose(fp);
    const char* rp = n == 0 ? nullptr : std::strrchr(buf.data(), ')');
    return rp && rp[1] == ' ' ? rp[2] : '?';
}

void testFocusPolicy() {
    using artseek::FocusRootCandidate;
    using artseek::TreeFocusMode;
    const std::vector<FocusRootCandidate> roots = {
        {0x1000, 0x2000, true, true, 0, false},
        {0x3000, 0x4000, true, true, 4, true},
        {0x5000, 0x6000, false, true, 0, true},
    };

    auto focusedVisible = artseek::selectFocusRoots(roots, TreeFocusMode::kAuto);
    CHECK(focusedVisible.indices == std::vector<size_t>{0});
    CHECK(focusedVisible.reason == "focused_visible");

    auto strict = artseek::selectFocusRoots(roots, TreeFocusMode::kStrict);
    CHECK((strict.indices == std::vector<size_t>{0, 1}));
    CHECK(strict.focusMatched);

    auto explicitRoot = artseek::selectFocusRoots(roots, TreeFocusMode::kStrict, 0x6000);
    CHECK(explicitRoot.indices == std::vector<size_t>{2});
    CHECK(explicitRoot.reason == "explicit_root_addr");
    CHECK(!explicitRoot.focusMatched);

    auto missingRoot = artseek::selectFocusRoots(roots, TreeFocusMode::kAuto, 0xdead);
    CHECK(missingRoot.indices.empty());
    CHECK(missingRoot.reason == "root_not_found");

    const std::vector<FocusRootCandidate> background = {
        {0x7000, 0x8000, true, false, 4, false},
    };
    auto fallback = artseek::selectFocusRoots(background, TreeFocusMode::kAuto);
    CHECK(fallback.indices == std::vector<size_t>{0});
    CHECK(fallback.reason == "single_added_background");
    std::puts("PASS focus policy");
}

void testShortRead() {
    constexpr uint64_t address = 0x5000;
    int calls = 0;
    artseek::ProcMem mem([&](int, uint64_t addr, void* dst, size_t len) -> ssize_t {
        CHECK(addr == address);
        CHECK(len == 4096);
        ++calls;
        if (calls <= 2) {
            std::memset(dst, 0x5a, 128);
            return 128;
        }
        std::memset(dst, 0x3c, len);
        return static_cast<ssize_t>(len);
    });
    std::string error;
    CHECK(mem.open(::getpid(), &error));

    std::array<uint8_t, 16> out{};
    out.fill(0xa5);
    CHECK(!mem.readBytes(address, out.data(), out.size()));
    CHECK(calls == 1);
    CHECK(out[0] == 0xa5); // A failed page is never exposed as partial/zero-filled data.
    CHECK(out[15] == 0xa5);
    CHECK(mem.readErrorCount() == 1);
    CHECK(mem.shortReadCount() == 1);
    CHECK(mem.pageReads() == 1);
    CHECK(mem.lastReadError().has_value());
    CHECK(mem.lastReadError()->requested == 4096);
    CHECK(mem.lastReadError()->completed == 128);
    CHECK(mem.lastReadError()->errnoValue == 0);

    CHECK(!mem.readBytes(address, out.data(), out.size()));
    CHECK(calls == 2); // The partial page must not have been cached.
    CHECK(mem.readErrorCount() == 2);
    CHECK(mem.shortReadCount() == 2);

    CHECK(mem.readBytes(address, out.data(), out.size()));
    CHECK(calls == 3);
    for (uint8_t byte : out) CHECK(byte == 0x3c);
    CHECK(mem.readErrorCount() == 2); // A successful retry leaves the historical diagnostics intact.
    std::puts("PASS short read rejection and retry");
}

pid_t spawnRunningChild() {
    pid_t pid = ::fork();
    if (pid == 0) {
        for (;;) ::pause();
        _exit(0);
    }
    return pid;
}

pid_t spawnPreStoppedChild() {
    pid_t pid = ::fork();
    if (pid == 0) {
        ::raise(SIGSTOP);
        for (;;) ::pause();
        _exit(0);
    }
    if (pid > 0) {
        int status = 0;
        CHECK(::waitpid(pid, &status, WUNTRACED) == pid);
        CHECK(WIFSTOPPED(status));
    }
    return pid;
}

void reap(pid_t pid) {
    if (pid <= 0) return;
    ::kill(pid, SIGCONT);
    ::kill(pid, SIGKILL);
    int status = 0;
    while (::waitpid(pid, &status, 0) < 0 && errno == EINTR) {}
}

void testPreStoppedPreserved() {
    pid_t pid = spawnPreStoppedChild();
    CHECK(pid > 0);
    if (pid <= 0) return;
    CHECK(processState(pid) == 'T');
    artseek::FreezerStats stats;
    int64_t frozenMs = -1;
    {
        artseek::ThreadFreezer freezer(pid, true, &frozenMs, &stats);
        CHECK(stats.requested);
        CHECK(stats.complete);
        CHECK(stats.enumerated == 1);
        CHECK(stats.alreadyStopped == 1);
        CHECK(stats.stopSignals == 0);
        CHECK(stats.stopped == 0);
    }
    CHECK(stats.resumeSignals == 0); // Never release a stop owned by another agent/debugger.
    CHECK(stats.resumeFailed == 0);
    CHECK(frozenMs >= 0);
    CHECK(processState(pid) == 'T');
    std::puts("PASS pre-stopped process remains stopped after freezer release");
    reap(pid);
}

void testOwnedStopResumed() {
    pid_t pid = spawnRunningChild();
    CHECK(pid > 0);
    if (pid <= 0) return;
    artseek::FreezerStats stats;
    {
        artseek::ThreadFreezer freezer(pid, true, nullptr, &stats);
        CHECK(stats.stopSignals == 1);
        CHECK(stats.stopped == 1);
        CHECK(processState(pid) == 'T');
    }
    CHECK(stats.resumeSignals == 1);
    CHECK(stats.resumeFailed == 0);
    CHECK(processState(pid) != 'T');
    CHECK(processState(pid) != '?');
    std::puts("PASS freezer-owned stop is resumed");
    reap(pid);
}

void testStatsMerge() {
    artseek::FreezerStats total;
    artseek::FreezerStats first;
    first.requested = true;
    first.complete = true;
    first.stopped = 2;
    first.resumeSignals = 2;
    first.frozenMs = 7;
    artseek::FreezerStats second;
    second.requested = true;
    second.complete = false;
    second.notStopped = 1;
    second.lastErrno = EPERM;
    second.frozenMs = 11;
    total.merge(first);
    total.merge(second);
    CHECK(total.requested);
    CHECK(!total.complete);
    CHECK(total.stopped == 2);
    CHECK(total.resumeSignals == 2);
    CHECK(total.notStopped == 1);
    CHECK(total.lastErrno == EPERM);
    CHECK(total.frozenMs == 18);
    std::puts("PASS cumulative freezer statistics merge");
}

} // namespace

int main() {
    testFocusPolicy();
    testShortRead();
    testPreStoppedPreserved();
    testOwnedStopResumed();
    testStatsMerge();
    if (failures != 0) {
        std::fprintf(stderr, "native_regression_test: %d failure(s)\n", failures);
        return 1;
    }
    std::puts("native_regression_test: ALL PASS");
    return 0;
}
