package com.im.pivot.monitor;

import org.springframework.stereotype.Component;

import java.io.File;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 服务器系统与 JVM 监控采集服务
 */
@Component
public class ServerMonitor {

    public Map<String, Object> stats() {
        Map<String, Object> result = new HashMap<>();
        result.put("system", systemStats());
        result.put("jvm", jvmStats());
        result.put("timestamp", new Date());
        return result;
    }

    private Map<String, Object> systemStats() {
        com.sun.management.OperatingSystemMXBean os =
                (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

        Map<String, Object> system = new HashMap<>();
        system.put("os", os.getName());
        system.put("arch", os.getArch());
        system.put("version", os.getVersion());
        system.put("availableProcessors", os.getAvailableProcessors());

        Map<String, Object> cpu = new HashMap<>();
        cpu.put("systemLoad", percentage(os.getSystemCpuLoad()));
        cpu.put("processLoad", percentage(os.getProcessCpuLoad()));
        system.put("cpu", cpu);

        long totalMem = os.getTotalMemorySize();
        long freeMem = os.getFreeMemorySize();
        long usedMem = totalMem - freeMem;
        Map<String, Object> memory = new HashMap<>();
        memory.put("total", totalMem);
        memory.put("free", freeMem);
        memory.put("used", usedMem);
        memory.put("usedPercent", percent(usedMem, totalMem));
        system.put("memory", memory);

        List<Map<String, Object>> disks = new ArrayList<>();
        for (File root : File.listRoots()) {
            long total = root.getTotalSpace();
            long free = root.getFreeSpace();
            long used = total - free;
            Map<String, Object> disk = new HashMap<>();
            disk.put("path", root.getPath());
            disk.put("total", total);
            disk.put("free", free);
            disk.put("usable", root.getUsableSpace());
            disk.put("used", used);
            disk.put("usedPercent", percent(used, total));
            disks.add(disk);
        }
        system.put("disk", disks);
        return system;
    }

    private Map<String, Object> jvmStats() {
        Map<String, Object> jvm = new HashMap<>();
        jvm.put("heap", memMap(ManagementFactory.getMemoryMXBean().getHeapMemoryUsage()));
        jvm.put("nonHeap", memMap(ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage()));
        jvm.put("gc", gcStats());
        return jvm;
    }

    private Map<String, Object> memMap(MemoryUsage usage) {
        Map<String, Object> m = new HashMap<>();
        m.put("used", usage.getUsed());
        m.put("committed", usage.getCommitted());
        m.put("max", usage.getMax());
        m.put("init", usage.getInit());
        m.put("usedPercent", percent(usage.getUsed(), usage.getCommitted()));
        return m;
    }

    private Map<String, Object> gcStats() {
        long count = 0;
        long time = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (gc.getCollectionCount() >= 0) count += gc.getCollectionCount();
            if (gc.getCollectionTime() >= 0) time += gc.getCollectionTime();
        }
        Map<String, Object> gc = new HashMap<>();
        gc.put("collectionCount", count);
        gc.put("collectionTimeMs", time);
        return gc;
    }

    /** 0.0~1.0 负载转百分比；不可用为 -1 */
    private static double percentage(double v) {
        if (v < 0) return -1;
        return Math.round(v * 100 * 100) / 100.0;
    }

    /** 百分比，保留两位 */
    private static double percent(long used, long total) {
        if (total <= 0) return 0;
        return Math.round((used * 10000.0) / total) / 100.0;
    }
}