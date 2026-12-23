#pragma once

// Eta-L fork: testable ViewRoot focus selection; upstream baseline is v0.1.2.

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace artseek {

enum class TreeFocusMode {
    kAll,
    kStrict,
    kAuto,
};

inline const char* treeFocusModeName(TreeFocusMode mode) {
    switch (mode) {
        case TreeFocusMode::kStrict: return "strict";
        case TreeFocusMode::kAuto: return "auto";
        case TreeFocusMode::kAll: return "all";
    }
    return "all";
}

struct FocusRootCandidate {
    uint64_t rootAddr = 0;
    uint64_t viewAddr = 0;
    bool added = false;
    bool hasWindowFocus = false;
    int32_t windowVisibility = 0;
    bool resumedActivity = false;
};

struct FocusRootSelection {
    std::vector<size_t> indices;
    std::string reason;
    bool focusMatched = false;
};

// Explicit rootAddr is intentionally handled before every focus mode. This is
// required for background virtual displays, where a valid root may have no
// window focus and windowVisibility != 0.
inline FocusRootSelection selectFocusRoots(const std::vector<FocusRootCandidate>& roots,
                                           TreeFocusMode mode,
                                           uint64_t explicitRootAddr = 0) {
    FocusRootSelection out;
    auto finish = [&out, &roots]() {
        for (size_t i : out.indices) {
            if (roots[i].added && roots[i].hasWindowFocus) {
                out.focusMatched = true;
                break;
            }
        }
        return out;
    };
    auto selectAll = [&out, &roots]() {
        for (size_t i = 0; i < roots.size(); ++i) out.indices.push_back(i);
    };

    if (explicitRootAddr != 0) {
        for (size_t i = 0; i < roots.size(); ++i) {
            if (roots[i].rootAddr == explicitRootAddr || roots[i].viewAddr == explicitRootAddr) {
                out.indices.push_back(i);
                out.reason = "explicit_root_addr";
                return finish();
            }
        }
        out.reason = "root_not_found";
        return finish();
    }

    if (mode == TreeFocusMode::kAll) {
        selectAll();
        out.reason = roots.empty() ? "no_view_root" : "all_roots";
        return finish();
    }

    if (mode == TreeFocusMode::kStrict) {
        for (size_t i = 0; i < roots.size(); ++i) {
            if (roots[i].added && roots[i].hasWindowFocus) out.indices.push_back(i);
        }
        out.reason = out.indices.empty() ? "no_focused_root" : "strict_focus";
        return finish();
    }

    auto selectWhere = [&out, &roots](const auto& pred) {
        for (size_t i = 0; i < roots.size(); ++i) {
            if (pred(roots[i])) out.indices.push_back(i);
        }
        return !out.indices.empty();
    };

    if (selectWhere([](const FocusRootCandidate& r) {
            return r.added && r.hasWindowFocus && r.windowVisibility == 0;
        })) {
        out.reason = "focused_visible";
        return finish();
    }
    if (selectWhere([](const FocusRootCandidate& r) {
            return r.added && r.windowVisibility == 0;
        })) {
        out.reason = "visible_added";
        return finish();
    }
    if (selectWhere([](const FocusRootCandidate& r) {
            return r.added && r.resumedActivity;
        })) {
        out.reason = "resumed_added";
        return finish();
    }
    if (selectWhere([](const FocusRootCandidate& r) { return r.added; })) {
        out.reason = out.indices.size() == 1 ? "single_added_background" : "added_fallback";
        return finish();
    }

    out.reason = roots.empty() ? "no_view_root" : "no_added_root";
    return finish();
}

} // namespace artseek
