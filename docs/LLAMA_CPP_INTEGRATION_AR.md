# AURORA native inference runtime

AURORA integrates the upstream [llama.cpp](https://github.com/ggml-org/llama.cpp) C/C++ inference runtime.

- Upstream release: `v1.2.0` (pinned in CMake FetchContent).
- Android ABI in this build: `arm64-v8a`.
- Integration: Android NDK + CMake + JNI.
- Model: existing Qwen3-0.6B Q3_K_M GGUF managed by ModelManager.
- Initial context window: 2048 tokens; generation capped at 512 tokens.
- CPU inference only; no GPU offload is enabled.
- Native generation runs on AURORA's background executor.

The first integration provides single-prompt inference. Conversation-history packing, streaming token callbacks, cancellation, memory-pressure adaptation, and on-device performance tests remain follow-up work. A successful APK build proves native compilation and packaging, not runtime inference on a physical phone.


## حالة التنفيذ الحالية

تم توصيل مسار التحميل والتوليد الأولي عبر JNI في فرع التطوير. لم يُثبت نجاح البناء الأصلي أو صحة الاستدلال على جهاز فعلي بعد؛ يجب انتظار GitHub Actions ثم تجربة ملف GGUF على هاتف ARM64. الواجهة الحالية تنتظر اكتمال التوليد قبل عرض الرد، وسيأتي البث التدريجي والإلغاء وإدارة سجل المحادثة في مراحل لاحقة.
