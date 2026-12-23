#include "art.hpp"
#include "calibrate.hpp"
#include "freezer.hpp"
#include "json.hpp"
#include "layout.hpp"
#include "mem.hpp"
#include "query.hpp"
#include "view.hpp"

#include <chrono>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <poll.h>
#include <string>
#include <unistd.h>
#include <vector>

namespace artseek {

static constexpr const char* kVersion = "0.1.2";
static constexpr const char* kDefaultCacheDir = "/data/local/tmp/.artseek";

struct ServerState {
    std::string cacheDir = kDefaultCacheDir;
    std::string layoutPath;
    bool layoutLoaded = false;
    ArtLayout layout;
    RuntimeManager rtMgr;

    explicit ServerState(std::string dir)
        : cacheDir(std::move(dir)),
          layoutPath(cacheDir + "/layout.json"),
          rtMgr(layout) {
        std::string err;
        if (loadLayoutFile(layoutPath, layout, &err)) {
            layoutLoaded = true;
            rtMgr.setLayout(layout);
        }
    }

    bool ensureCalibrated(bool force, bool& didCalibrate, std::string* err) {
        if (!force && layoutLoaded) return true;
        std::fprintf(stderr, "[artseek] %s calibrating ART layout via embedded sentinel...\n",
                     force ? "force" : "auto");
        ArtLayout fresh;
        if (!calibrateWithEmbeddedSentinel(cacheDir, fresh, err)) {
            return false;
        }
        layout = std::move(fresh);
        layoutLoaded = true;
        didCalibrate = true;
        rtMgr.setLayout(layout);
        std::fprintf(stderr, "[artseek] calibration succeeded, saved %s\n", layoutPath.c_str());
        return true;
    }

    struct ResolvedTarget {
        int pid = 0;
        uint64_t starttime = 0;
        std::string pkg;
        std::string processName;
    };

    std::optional<ResolvedTarget> resolveTarget(const Json& req, std::string* errCode,
                                                std::string* errMsg) {
        auto fail = [&](const char* code, const std::string& msg) -> std::optional<ResolvedTarget> {
            if (errCode) *errCode = code;
            if (errMsg) *errMsg = msg;
            return std::nullopt;
        };

        bool hasPid = req.has("pid") && !req.get("pid").isNull();
        bool hasPkg = req.has("pkg") && !req.get("pkg").isNull();
        int pid = 0;
        std::string pkg;
        if (hasPid) {
            const Json& value = req.get("pid");
            int64_t raw = value.asInt(0);
            if (!value.isInt() || raw <= 0 || raw > static_cast<int64_t>(INT32_MAX)) {
                return fail("INVALID_QUERY", "'pid' must be a positive 32-bit integer");
            }
            pid = static_cast<int>(raw);
        }
        if (hasPkg) {
            if (!req.get("pkg").isString() || req.get("pkg").asString().empty()) {
                return fail("INVALID_QUERY", "'pkg' must be a non-empty string");
            }
            pkg = req.get("pkg").asString();
        }
        if (!hasPid && !hasPkg) return fail("INVALID_QUERY", "request requires 'pid' or 'pkg'");

        uint64_t expectedStarttime = 0;
        for (const char* key : {"expectedStarttime", "expected_starttime"}) {
            if (!req.has(key)) continue;
            const Json& value = req.get(key);
            int64_t raw = value.asInt(0);
            if (!value.isInt() || raw <= 0) {
                return fail("INVALID_QUERY", std::string("'") + key + "' must be a positive integer");
            }
            if (expectedStarttime != 0 && expectedStarttime != static_cast<uint64_t>(raw)) {
                return fail("INVALID_QUERY", "conflicting expectedStarttime values");
            }
            expectedStarttime = static_cast<uint64_t>(raw);
        }

        if (pid <= 0) {
            auto found = findPidByPackage(pkg);
            if (!found) return fail("PROCESS_NOT_FOUND", "package '" + pkg + "' not running");
            pid = *found;
        }
        auto starttime = readProcStartTime(pid);
        if (!starttime) return fail("PROCESS_NOT_FOUND", "pid " + std::to_string(pid) + " not found");
        auto processName = readProcName(pid);
        if (!pkg.empty()) {
            if (!processName) {
                return fail("TARGET_IDENTITY_FAILED", "cannot read cmdline for pid " + std::to_string(pid));
            }
            if (!processNameMatchesPackage(*processName, pkg)) {
                return fail("TARGET_PACKAGE_MISMATCH", "pid " + std::to_string(pid) + " cmdline '" +
                                *processName + "' does not match package '" + pkg + "'");
            }
        }
        if (expectedStarttime != 0 && *starttime != expectedStarttime) {
            return fail("PROCESS_STARTTIME_MISMATCH", "pid " + std::to_string(pid) +
                            " starttime mismatch: expected " + std::to_string(expectedStarttime) +
                            ", actual " + std::to_string(*starttime));
        }
        return ResolvedTarget{pid, *starttime, std::move(pkg), processName.value_or("")};
    }

    bool verifyTarget(const ResolvedTarget& target, std::string* errCode, std::string* errMsg) const {
        auto currentStart = readProcStartTime(target.pid);
        if (!currentStart) {
            if (errCode) *errCode = "PROCESS_NOT_FOUND";
            if (errMsg) *errMsg = "pid " + std::to_string(target.pid) + " exited";
            return false;
        }
        if (*currentStart != target.starttime) {
            if (errCode) *errCode = "PROCESS_CHANGED";
            if (errMsg) *errMsg = "pid " + std::to_string(target.pid) + " changed starttime from " +
                                  std::to_string(target.starttime) + " to " + std::to_string(*currentStart);
            return false;
        }
        auto currentName = readProcName(target.pid);
        if (!currentName) {
            if (errCode) *errCode = "TARGET_IDENTITY_FAILED";
            if (errMsg) *errMsg = "cannot re-read cmdline for pid " + std::to_string(target.pid);
            return false;
        }
        if (!target.pkg.empty() && !processNameMatchesPackage(*currentName, target.pkg)) {
            if (errCode) *errCode = "TARGET_PACKAGE_MISMATCH";
            if (errMsg) *errMsg = "pid " + std::to_string(target.pid) + " cmdline '" + *currentName +
                                  "' no longer matches package '" + target.pkg + "'";
            return false;
        }
        if (!target.processName.empty() && *currentName != target.processName) {
            if (errCode) *errCode = "PROCESS_CHANGED";
            if (errMsg) *errMsg = "pid " + std::to_string(target.pid) + " cmdline changed from '" +
                                  target.processName + "' to '" + *currentName + "'";
            return false;
        }
        return true;
    }

    static std::string hexAddress(uint64_t addr) {
        char buf[32];
        std::snprintf(buf, sizeof(buf), "0x%llx", static_cast<unsigned long long>(addr));
        return buf;
    }

    static void appendDiagnostics(Json& meta, const ProcMem* mem, const FreezerStats* freezer) {
        if (mem) {
            Json read = Json::object({
                {"pageReads", mem->pageReads()},
                {"readErrors", mem->readErrorCount()},
                {"shortReads", mem->shortReadCount()},
                {"incomplete", mem->readErrorCount() != 0},
            });
            const auto& last = mem->lastReadError();
            if (last) {
                Json error = Json::object({
                    {"addr", hexAddress(last->addr)},
                    {"requested", last->requested},
                    {"completed", last->completed},
                    {"errno", last->errnoValue},
                });
                error.set("message", last->errnoValue != 0
                                         ? std::string(std::strerror(last->errnoValue))
                                         : std::string("short read; missing bytes were not cached or zero-filled"));
                read.set("lastError", std::move(error));
            }
            meta.set("read", std::move(read));
        }
        if (freezer) {
            meta.set("freezer", Json::object({
                {"requested", freezer->requested},
                {"complete", freezer->complete},
                {"enumerated", freezer->enumerated},
                {"newThreads", freezer->newThreads},
                {"alreadyStopped", freezer->alreadyStopped},
                {"lateStopped", freezer->lateStopped},
                {"exited", freezer->exited},
                {"stateErrors", freezer->stateErrors},
                {"stopSignals", freezer->stopSignals},
                {"stopFailed", freezer->stopFailed},
                {"stopped", freezer->stopped},
                {"notStopped", freezer->notStopped},
                {"resumeSignals", freezer->resumeSignals},
                {"resumeFailed", freezer->resumeFailed},
                {"vanished", freezer->vanished},
                {"lastErrno", freezer->lastErrno},
            }));
        }
    }

    Json makeError(const Json& id, const std::string& code, const std::string& msg,
                   int64_t elapsedMs, int pid = 0, uint64_t starttime = 0,
                   int64_t frozenMs = 0, bool cacheHit = false, bool recalibrated = false,
                   const ProcMem* mem = nullptr, const FreezerStats* freezer = nullptr) {
        Json meta = Json::object();
        if (pid > 0) meta.set("pid", pid);
        if (starttime > 0) meta.set("starttime", starttime);
        meta.set("elapsedMs", elapsedMs);
        if (pid > 0) {
            meta.set("frozenMs", frozenMs);
            meta.set("cacheHit", cacheHit);
            meta.set("recalibrated", recalibrated);
        }
        appendDiagnostics(meta, mem, freezer);
        Json resp = Json::object();
        if (!id.isNull()) resp.set("id", id);
        resp.set("ok", false);
        resp.set("meta", std::move(meta));
        resp.set("data", Json(nullptr));
        resp.set("error", Json::object({{"code", code}, {"message", msg}}));
        return resp;
    }

    Json makeOk(const Json& id, Json data, int64_t elapsedMs,
                int pid = 0, uint64_t starttime = 0,
                int64_t frozenMs = 0, bool cacheHit = false, bool recalibrated = false,
                const ProcMem* mem = nullptr, const FreezerStats* freezer = nullptr) {
        Json meta = Json::object();
        if (pid > 0) meta.set("pid", pid);
        if (starttime > 0) meta.set("starttime", starttime);
        meta.set("elapsedMs", elapsedMs);
        meta.set("frozenMs", frozenMs);
        meta.set("cacheHit", cacheHit);
        meta.set("recalibrated", recalibrated);
        appendDiagnostics(meta, mem, freezer);

        Json resp = Json::object();
        if (!id.isNull()) resp.set("id", id);
        resp.set("ok", true);
        resp.set("meta", std::move(meta));
        resp.set("data", std::move(data));
        resp.set("error", Json(nullptr));
        return resp;
    }

    Json finalizeTargetResponse(Json response, const ResolvedTarget& target, int64_t elapsedMs) {
        Json meta = response.get("meta").isObject() ? response.get("meta") : Json::object();
        meta.set("pid", target.pid);
        meta.set("starttime", target.starttime);
        meta.set("snapshotId", std::to_string(target.pid) + ":" + std::to_string(target.starttime));
        if (!target.pkg.empty()) meta.set("pkg", target.pkg);
        if (!target.processName.empty()) meta.set("processName", target.processName);
        meta.set("elapsedMs", elapsedMs);

        std::string identityCode, identityMsg;
        if (verifyTarget(target, &identityCode, &identityMsg)) {
            meta.set("identityVerified", true);
            response.set("meta", std::move(meta));
            return response;
        }
        meta.set("identityVerified", false);
        Json out = Json::object();
        Json responseId = response.get("id");
        if (!responseId.isNull()) out.set("id", responseId);
        out.set("ok", false);
        out.set("meta", std::move(meta));
        out.set("data", Json(nullptr));
        out.set("error", Json::object({{"code", identityCode}, {"message", identityMsg}}));
        return out;
    }

    Json handleRequest(const Json& req) {
        auto t0 = std::chrono::steady_clock::now();
        auto elapsed = [&]() -> int64_t {
            return std::chrono::duration_cast<std::chrono::milliseconds>(
                       std::chrono::steady_clock::now() - t0)
                .count();
        };

        Json id = req.has("id") ? req.get("id") : Json(nullptr);
        if (!req.isObject()) {
            return makeError(id, "INVALID_QUERY", "request must be a JSON object", elapsed());
        }
        std::string op = req.get("op").asString();
        if (op.empty()) {
            return makeError(id, "INVALID_QUERY", "missing required string field 'op'", elapsed());
        }
        const Json& params = req.has("params") && req.get("params").isObject()
                                 ? req.get("params")
                                 : Json::object();

        // 1) ping (no target process needed)
        if (op == "ping") {
            Json data = Json::object({
                {"version", kVersion},
                {"cacheDir", cacheDir},
                {"layoutLoaded", layoutLoaded},
                {"layoutPath", layoutPath},
                {"hasEmbeddedSentinel", hasEmbeddedSentinel()}
            });
            return makeOk(id, std::move(data), elapsed());
        }

        // 2) calibrate (no target process needed)
        if (op == "calibrate") {
            bool didCal = false;
            std::string calErr;
            if (!ensureCalibrated(true, didCal, &calErr)) {
                return makeError(id, "CALIBRATION_FAILED", calErr, elapsed());
            }
            int64_t ms = elapsed();
            Json data = Json::object({
                {"layout", layout.toNumericMap()},
                {"layoutPath", layoutPath},
                {"elapsedMs", ms}
            });
            return makeOk(id, std::move(data), ms, 0, 0, 0, false, true);
        }

        // All remaining ops require a stable (pid, starttime) target identity.
        std::string targetErrCode, targetErrMsg;
        auto targetOpt = resolveTarget(req, &targetErrCode, &targetErrMsg);
        if (!targetOpt) {
            return makeError(id, targetErrCode, targetErrMsg, elapsed());
        }
        const ResolvedTarget& target = *targetOpt;
        const int pid = target.pid;
        auto finalize = [&](Json response) {
            return finalizeTargetResponse(std::move(response), target, elapsed());
        };
        bool freeze = req.get("freeze").asBool(false);
        bool madvise = req.has("madvise") ? req.get("madvise").asBool(true) : true;
        bool recalibrated = false;

        // 3) selfcheck
        if (op == "selfcheck") {
            bool autoRecal = params.has("autoRecalibrate") ? params.get("autoRecalibrate").asBool(true) : true;
            if (!layoutLoaded && autoRecal) {
                std::string calErr;
                if (!ensureCalibrated(false, recalibrated, &calErr)) {
                    return finalize(makeError(id, "CALIBRATION_FAILED", calErr, elapsed(),
                                              pid, target.starttime, 0, false, recalibrated));
                }
            }

            std::string acqErr;
            auto h = rtMgr.acquire(pid, &acqErr, target.starttime);
            if (!h) {
                return finalize(makeError(id, "PROCESS_NOT_FOUND", acqErr, elapsed(),
                                          pid, target.starttime));
            }
            int64_t frozenMs = 0;
            FreezerStats freezerStats;
            SelfCheckReport rep;
            {
                ThreadFreezer freezer(pid, freeze, &frozenMs, &freezerStats);
                rep = runSelfCheck(*h->rt, pid);
            }
            h->rt->endRequest(madvise);

            if (!rep.passed && autoRecal && !recalibrated) {
                std::fprintf(stderr, "[artseek] selfcheck failed, auto-recalibrating...\n");
                std::string calErr;
                if (ensureCalibrated(true, recalibrated, &calErr)) {
                    auto h2 = rtMgr.acquire(pid, &acqErr, target.starttime);
                    if (h2) {
                        int64_t retryFrozenMs = 0;
                        FreezerStats retryStats;
                        {
                            ThreadFreezer freezer(pid, freeze, &retryFrozenMs, &retryStats);
                            rep = runSelfCheck(*h2->rt, pid);
                        }
                        frozenMs += retryFrozenMs;
                        freezerStats.merge(retryStats);
                        h2->rt->endRequest(madvise);
                        h = h2;
                    }
                }
            }
            return finalize(makeOk(id, rep.toJson(recalibrated, layout), elapsed(),
                                   pid, target.starttime, frozenMs, h->cacheHit, recalibrated,
                                   &h->rt->mem(), &freezerStats));
        }

        // 4) Target ops: roots, tree, strsearch, dumpobj, whorefs, instances, query, batch
        if (!layoutLoaded) {
            std::string calErr;
            if (!ensureCalibrated(false, recalibrated, &calErr)) {
                return finalize(makeError(id, "CALIBRATION_FAILED", calErr, elapsed(),
                                          pid, target.starttime, 0, false, recalibrated));
            }
        }

        std::string acqErr;
        auto h = rtMgr.acquire(pid, &acqErr, target.starttime);
        if (!h) {
            return finalize(makeError(id, "PROCESS_NOT_FOUND", acqErr, elapsed(),
                                      pid, target.starttime));
        }

        // Validate layout on cold process attach (or reload after calibration)
        if (!h->cacheHit) {
            std::string valReason;
            if (!h->rt->quickValidate(&valReason)) {
                h->rt->endRequest(false);
                if (!recalibrated) {
                    std::fprintf(stderr, "[artseek] layout validation failed (%s), auto-recalibrating...\n",
                                 valReason.c_str());
                    std::string calErr;
                    if (!ensureCalibrated(true, recalibrated, &calErr)) {
                        return finalize(makeError(id, "CALIBRATION_FAILED",
                                         "validation failed (" + valReason + ") and recalibration failed: " + calErr,
                                         elapsed(), pid, target.starttime, 0, h->cacheHit, recalibrated,
                                         &h->rt->mem()));
                    }
                    h = rtMgr.acquire(pid, &acqErr, target.starttime);
                    if (!h) {
                        return finalize(makeError(id, "PROCESS_NOT_FOUND", acqErr, elapsed(),
                                                  pid, target.starttime));
                    }
                    if (!h->rt->quickValidate(&valReason)) {
                        h->rt->endRequest(madvise);
                        return finalize(makeError(id, "CALIBRATION_FAILED",
                                         "layout still invalid after recalibration: " + valReason,
                                         elapsed(), pid, target.starttime, 0, h->cacheHit, recalibrated,
                                         &h->rt->mem()));
                    }
                } else {
                    return finalize(makeError(id, "CALIBRATION_FAILED",
                                     "layout validation failed: " + valReason,
                                     elapsed(), pid, target.starttime, 0, h->cacheHit, recalibrated,
                                     &h->rt->mem()));
                }
            }
        }

        int64_t frozenMs = 0;
        FreezerStats freezerStats;

        if (op == "batch") {
            if (!params.has("queries") || !params.get("queries").isArray()) {
                h->rt->endRequest(madvise);
                return finalize(makeError(id, "INVALID_QUERY", "batch requires array 'queries'",
                                 elapsed(), pid, target.starttime, 0, h->cacheHit, recalibrated,
                                 &h->rt->mem(), &freezerStats));
            }
            Json results = Json::array();
            {
                // Single freeze window for ALL sub-queries!
                ThreadFreezer freezer(pid, freeze, &frozenMs, &freezerStats);
                for (const Json& sub : params.get("queries").asArray()) {
                    Json item = Json::object();
                    if (sub.has("id")) item.set("id", sub.get("id"));
                    if (!sub.isObject() || !sub.get("op").isString()) {
                        item.set("ok", false);
                        item.set("error", Json::object({{"code", "INVALID_QUERY"}, {"message", "invalid sub-query"}}));
                        results.push(std::move(item));
                        continue;
                    }
                    std::string subOp = sub.get("op").asString();
                    const Json& subParams = sub.has("params") && sub.get("params").isObject()
                                                ? sub.get("params")
                                                : Json::object();
                    OpResult r = dispatchTargetOp(*h->rt, pid, subOp, subParams);
                    item.set("ok", r.ok);
                    if (r.ok) {
                        item.set("data", std::move(r.data));
                    } else {
                        item.set("error", Json::object({{"code", r.errorCode}, {"message", r.errorMessage}}));
                    }
                    results.push(std::move(item));
                }
            }
            h->rt->endRequest(madvise);
            return finalize(makeOk(id, Json::object({{"results", std::move(results)}}), elapsed(),
                          pid, target.starttime, frozenMs, h->cacheHit, recalibrated,
                          &h->rt->mem(), &freezerStats));
        }

        OpResult res;
        {
            ThreadFreezer freezer(pid, freeze, &frozenMs, &freezerStats);
            res = dispatchTargetOp(*h->rt, pid, op, params);
        }
        h->rt->endRequest(madvise);

        if (!res.ok) {
            return finalize(makeError(id, res.errorCode, res.errorMessage, elapsed(),
                             pid, target.starttime, frozenMs, h->cacheHit, recalibrated,
                             &h->rt->mem(), &freezerStats));
        }
        return finalize(makeOk(id, std::move(res.data), elapsed(),
                      pid, target.starttime, frozenMs, h->cacheHit, recalibrated,
                      &h->rt->mem(), &freezerStats));
    }
};

} // namespace artseek

static void printUsage() {
    std::fprintf(stderr,
                 "Usage:\n"
                 "  artseek [--cache-dir /data/local/tmp/.artseek] [--idle-ms 0]\n"
                 "  artseek --version\n"
                 "  artseek --calibrate [--cache-dir <dir>]\n"
                 "  artseek --selfcheck [--pid <pid> | --pkg <pkg>] [--cache-dir <dir>]\n");
}

int main(int argc, char** argv) {
    // Ignore SIGPIPE so writing to closed stdout exits cleanly instead of crashing
    ::signal(SIGPIPE, SIG_IGN);

    std::string cacheDir = artseek::kDefaultCacheDir;
    int idleMs = 0;
    bool flagVersion = false;
    bool flagCalibrate = false;
    bool flagSelfcheck = false;
    int cliPid = 0;
    std::string cliPkg;

    for (int i = 1; i < argc; ++i) {
        std::string a = argv[i];
        if (a == "--version" || a == "-v") {
            flagVersion = true;
        } else if (a == "--calibrate") {
            flagCalibrate = true;
        } else if (a == "--selfcheck") {
            flagSelfcheck = true;
        } else if (a == "--cache-dir" && i + 1 < argc) {
            cacheDir = argv[++i];
        } else if (a == "--idle-ms" && i + 1 < argc) {
            idleMs = std::atoi(argv[++i]);
        } else if (a == "--pid" && i + 1 < argc) {
            cliPid = std::atoi(argv[++i]);
        } else if (a == "--pkg" && i + 1 < argc) {
            cliPkg = argv[++i];
        } else if (a == "--help" || a == "-h") {
            printUsage();
            return 0;
        } else {
            std::fprintf(stderr, "[artseek] unknown argument: %s\n", a.c_str());
            printUsage();
            return 2;
        }
    }

    if (flagVersion) {
        std::printf("artseek %s\n", artseek::kVersion);
        std::fflush(stdout);
        return 0;
    }

    artseek::ServerState server(cacheDir);

    if (flagCalibrate) {
        artseek::Json req = artseek::Json::object({{"op", "calibrate"}});
        artseek::Json resp = server.handleRequest(req);
        std::string out = resp.dump();
        std::fwrite(out.data(), 1, out.size(), stdout);
        std::fputc('\n', stdout);
        std::fflush(stdout);
        return resp.get("ok").asBool(false) ? 0 : 1;
    }

    if (flagSelfcheck) {
        artseek::Json req = artseek::Json::object({{"op", "selfcheck"}});
        if (cliPid > 0) req.set("pid", cliPid);
        else if (!cliPkg.empty()) req.set("pkg", cliPkg);
        else {
            std::fprintf(stderr, "[artseek] --selfcheck requires --pid <pid> or --pkg <pkg>\n");
            return 2;
        }
        artseek::Json resp = server.handleRequest(req);
        std::string out = resp.dump();
        std::fwrite(out.data(), 1, out.size(), stdout);
        std::fputc('\n', stdout);
        std::fflush(stdout);
        bool passed = resp.get("ok").asBool(false) &&
                      resp.get("data").get("passed").asBool(false);
        return passed ? 0 : 1;
    }

    // Default mode: persistent reusable NDJSON stdio loop (also works cleanly for one-shot piped stdin)
    std::string rxBuf;
    rxBuf.reserve(4096);
    bool eof = false;

    auto processLine = [&](std::string_view line) {
        while (!line.empty() && (line.front() == ' ' || line.front() == '\t' || line.front() == '\r')) {
            line.remove_prefix(1);
        }
        while (!line.empty() && (line.back() == ' ' || line.back() == '\t' || line.back() == '\r')) {
            line.remove_suffix(1);
        }
        if (line.empty()) return;

        std::string perr;
        auto parsed = artseek::Json::parse(line, &perr);
        artseek::Json resp;
        if (!parsed) {
            resp = server.makeError(artseek::Json(nullptr), "INVALID_QUERY",
                                    "malformed JSON: " + perr, 0);
        } else {
            resp = server.handleRequest(*parsed);
        }
        std::string out = resp.dump();
        std::fwrite(out.data(), 1, out.size(), stdout);
        std::fputc('\n', stdout);
        std::fflush(stdout);
    };

    while (true) {
        // Drain any complete lines already buffered before waiting on poll()
        size_t nl = rxBuf.find('\n');
        while (nl != std::string::npos) {
            std::string line = rxBuf.substr(0, nl);
            rxBuf.erase(0, nl + 1);
            processLine(line);
            nl = rxBuf.find('\n');
        }
        if (eof) {
            if (!rxBuf.empty()) {
                processLine(rxBuf);
                rxBuf.clear();
            }
            break;
        }

        if (idleMs > 0) {
            struct pollfd pfd{STDIN_FILENO, POLLIN, 0};
            int pr = ::poll(&pfd, 1, idleMs);
            if (pr == 0) {
                std::fprintf(stderr, "[artseek] idle timeout (%dms), exiting\n", idleMs);
                break;
            }
            if (pr < 0) {
                if (errno == EINTR) continue;
                break;
            }
        }

        char tmp[4096];
        ssize_t n = ::read(STDIN_FILENO, tmp, sizeof(tmp));
        if (n > 0) {
            rxBuf.append(tmp, static_cast<size_t>(n));
        } else if (n == 0) {
            eof = true;
        } else {
            if (errno == EINTR) continue;
            break;
        }
    }

    return 0;
}
