# Eta-L artseek fork changes

基线：官方 v0.1.2，commit `04e5b62b3f5c6ffaf999c40b89c02f33f98dd3db`，MIT License。

本目录在官方协议上增加 Eta-L 的兼容与诊断改动：

- View 树支持 `focus_mode=all|strict|auto`；auto 在后台回退到可读 added root，显式 rootAddr 优先于焦点过滤。
- 响应增加焦点选择原因、候选 root 数量、进程 snapshotId、starttime、identityVerified 与读取诊断。
- 支持 `expectedStarttime` / `expected_starttime`，校验 pid+pkg 与进程启动时间，防止 PID 复用与进程重启误读。
- ProcMem 对短读/错误读记录地址、长度、errno，不把补零页当有效数据；字符串/Dex/对象字段读取失败向上报告。
- ThreadFreezer 只恢复本次成功停止的线程，记录预暂停线程与失败统计，不再额外发送进程级 SIGCONT。
- strsearch 支持 `textMaxChars` 限制命中正文长度，并标记截断。
- dumpobj 对读取失败返回 READ_FAILED，避免把失败字段伪装为空值。

保留官方 one-shot NDJSON、Root、只读与零注入语义。没有把 native 分页、跨进程 watchdog 或全量一致性快照伪装成已实现能力。native 被强杀/超时后的恢复仍需独立 watchdog 验证。

## 验证

```sh
cd /workspace/项目/Eta-L/升级401
g++ -std=c++20 -Wall -Wextra -Wpedantic -Ithird_party/artseek/native/src -fsyntax-only third_party/artseek/native/src/*.cpp
g++ -std=c++20 -O0 -g -Wall -Wextra -Wpedantic -pthread \
  -Ithird_party/artseek/native/src \
  third_party/artseek/native/tests/native_regression_test.cpp \
  third_party/artseek/native/src/mem.cpp -o native_regression_test
./native_regression_test
```

已通过：焦点策略、短读拒绝与重试、预暂停线程保留、本次停止恢复、统计合并；native 全源码语法检查通过。

## Android 构建

使用锁定的 NDK r30 官方工具链，输出 arm64 Android ELF。当前设备为 arm64 主机，x86_64 NDK 通过 qemu-user 与 tools/x86-runtime/root 的编译期运行库执行。优化后组件的实际设备验证与后续 APK 构建分开进行，不自动安装。
