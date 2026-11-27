#include "verba_mem_utils.h"

#include <jni.h>
#include <unistd.h>
#include <cstdio>
#include <cstring>

namespace verbaedge {

ProcMemoryStats read_proc_memory_kb() {
    ProcMemoryStats stats{};
    FILE* statm = std::fopen("/proc/self/statm", "r");
    if (statm != nullptr) {
        unsigned long size_pages = 0;
        unsigned long resident_pages = 0;
        if (std::fscanf(statm, "%lu %lu", &size_pages, &resident_pages) == 2) {
            const long page_kb = sysconf(_SC_PAGESIZE) / 1024;
            stats.vm_rss_kb = static_cast<int64_t>(resident_pages) * page_kb;
        }
        std::fclose(statm);
    }

    FILE* status = std::fopen("/proc/self/status", "r");
    if (status != nullptr) {
        char line[256];
        while (std::fgets(line, sizeof(line), status) != nullptr) {
            unsigned long kb = 0;
            if (std::sscanf(line, "VmHWM: %lu kB", &kb) == 1) {
                stats.vm_hwm_kb = static_cast<int64_t>(kb);
                break;
            }
        }
        std::fclose(status);
    }

    if (stats.vm_hwm_kb < stats.vm_rss_kb) {
        stats.vm_hwm_kb = stats.vm_rss_kb;
    }
    return stats;
}

}  // namespace verbaedge

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_verbaedge_assistant_nativebridge_NativeMemUtils_nativeReadProcRssAndHwmKb(
    JNIEnv* env,
    jobject /* thiz */) {
    const verbaedge::ProcMemoryStats stats = verbaedge::read_proc_memory_kb();
    jlongArray out = env->NewLongArray(2);
    if (out == nullptr) return nullptr;
    jlong values[2] = {stats.vm_rss_kb, stats.vm_hwm_kb};
    env->SetLongArrayRegion(out, 0, 2, values);
    return out;
}
