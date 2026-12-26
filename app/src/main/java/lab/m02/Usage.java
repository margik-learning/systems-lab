package lab.m02;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** What the whole app process has used since it started. Take it before and after a run and subtract. */
@RestController
class Usage {
    @GetMapping("/api/m02/usage")
    Map<String, Object> usage(@RequestParam(defaultValue = "false") boolean gc) {
        if (gc) System.gc();
        var os = (com.sun.management.UnixOperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long count = 0, ms = 0;
        for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) {
            count += Math.max(0, b.getCollectionCount());
            ms += Math.max(0, b.getCollectionTime());
        }
        long peak = 0;
        for (MemoryPoolMXBean p : ManagementFactory.getMemoryPoolMXBeans())
            if (p.getType() == MemoryType.HEAP) { peak += p.getPeakUsage().getUsed(); p.resetPeakUsage(); }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cpuMs", os.getProcessCpuTime() / 1_000_000);
        m.put("allocatedKb", threads.getTotalThreadAllocatedBytes() / 1024);
        m.put("gcCount", count);
        m.put("gcMs", ms);
        m.put("heapUsedMb", ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() >> 20);
        m.put("heapPeakMbSinceLastAsk", peak >> 20);
        m.put("threads", threads.getThreadCount());
        m.put("openFiles", os.getOpenFileDescriptorCount());
        return m;
    }
}
