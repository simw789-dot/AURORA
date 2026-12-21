# AURORA native inference runtime

AURORA integrates the upstream [llama.cpp](https://github.com/ggml-org/llama.cpp) C/C++ inference runtime.

- Upstream release: `v1.2.0` (pinned in CMake FetchContent).
- Android ABI in this build: `arm64-v8a`.
- Integration: Android NDK + CMake + JNI.
- Model: existing Qwen3-0.6B Q3_K_M GGUF managed by ModelManager.
- Initial context window: 2048 tokens; generation capped at 512 tokens.
- CPU inference only; no GPU offload is enabled.
- Native generation runs on AURORA's background executor.

The JNI call now packs recent conversation turns and relevant local-memory excerpts into the prompt. The current compatibility path re-evaluates the bounded full sequence after each token and explicitly clears llama memory before each replay, preventing duplicate KV positions. `llama_sampler_sample()` already accepts the sampled token, so AURORA does not accept it a second time. Streaming token callbacks, cancellation, memory-pressure adaptation, and on-device performance tests remain follow-up work. A successful APK build proves native compilation and packaging, not runtime inference on a physical phone.


## حالة التنفيذ الحالية

تم بناء مكتبات llama.cpp الأصلية وتغليفها في APK عبر NDK/CMake على arm64-v8a. جرى تصحيح إعادة تمرير كامل تسلسل الرموز في كل خطوة توليد لأن llama_process لا يحتفظ بذاكرة KV. أضيف تمرير سجل المحادثة الحديث ومقتطفات الذاكرة المحلية إلى النموذج، والتحقق من SHA-256 قبل التحميل. لم يُثبت الاستدلال على هاتف فعلي بعد؛ يلزم اختبار APK على جهاز ARM64. البث التدريجي والإلغاء واختبارات الأداء الفعلية ما زالت مراحل لاحقة.
