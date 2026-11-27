#pragma once

#include <cstdint>

namespace verbaedge {

struct ProcMemoryStats {
    int64_t vm_rss_kb = 0;
    int64_t vm_hwm_kb = 0;
};

ProcMemoryStats read_proc_memory_kb();

}  // namespace verbaedge
