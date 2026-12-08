
package hu.u_szeged.inf.fog.simulator.container.trace;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import hu.u_szeged.inf.fog.simulator.container.trace
        .ContainerEventTraceLoader.ContainerEvent;

/**
 * Loads real CPU usage measurements from Alibaba Trace 2017.
 */
public class AlibabaUsageTraceLoader {

    public static final long INTERVAL_TICKS = 300_000;

    /**
     * Represents one CPU usage measurement.
     */
    public static class UsageSample {

        public final long timestamp;
        public final String containerId;
        public final double cpuPercent;

        public UsageSample(
                long timestamp,
                String containerId,
                double cpuPercent) {

            this.timestamp = timestamp;
            this.containerId = containerId;
            this.cpuPercent = cpuPercent;
        }

        /**
         * Converts measured CPU usage to processing work.
         */
        public long getInstructions(
                double requestedCpus,
                double processingPower) {

            return Math.round(
                    cpuPercent / 100.0
                            * requestedCpus
                            * processingPower
                            * INTERVAL_TICKS);
        }
    }

    /**
     * Loads CPU measurements for selected containers.
     */
    public static List<UsageSample> load(
            String path,
            List<ContainerEvent> events,
            long traceOrigin,
            long windowStart,
            int windows) throws IOException {

        if (windows <= 0 || windowStart < traceOrigin) {
            throw new IllegalArgumentException(
                    "Invalid measurement window");
        }

        Set<String> selectedIds = new HashSet<>();

        for (ContainerEvent event : events) {
            selectedIds.add(event.containerId);
        }

        List<UsageSample> samples = new ArrayList<>();

        long windowEnd = windowStart + windows * 300L;

        try (BufferedReader reader =
                     Files.newBufferedReader(Path.of(path))) {

            String line;

            while ((line = reader.readLine()) != null) {

                if (line.isBlank()) {
                    continue;
                }

                String[] values = line.split(",", 4);

                if (values.length < 3) {
                    throw new IOException(
                            "Invalid usage record");
                }

                String containerId = values[1];

                // Ignore unrelated containers.
                if (!selectedIds.contains(containerId)) {
                    continue;
                }

                long timestamp =
                        Long.parseLong(values[0]);

                // Select the requested measurement period.
                if (timestamp < windowStart
                        || timestamp >= windowEnd) {
                    continue;
                }

                double cpuPercent =
                        Double.parseDouble(values[2]);

                if (!Double.isFinite(cpuPercent)
                        || cpuPercent < 0) {

                    throw new IOException(
                            "Invalid CPU usage");
                }

                // Use the same time origin as container events.
                long relativeTime =
                        (timestamp - traceOrigin) * 1000L;

                samples.add(new UsageSample(
                        relativeTime,
                        containerId,
                        cpuPercent));
            }
        }

        samples.sort(
                Comparator.comparingLong(
                                (UsageSample sample) -> sample.timestamp)
                        .thenComparing(sample -> sample.containerId));

        return samples;
    }
}
