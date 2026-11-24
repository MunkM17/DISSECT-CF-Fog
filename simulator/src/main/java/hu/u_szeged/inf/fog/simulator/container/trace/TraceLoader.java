
package hu.u_szeged.inf.fog.simulator.container.trace;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads workload tasks from a CSV trace file.
 */
public class TraceLoader {

    /**
     * Represents one application task from the trace.
     */
    public static class TraceTask {

        private final long arrivalTime;
        private final String taskId;
        private final double instructions;

        public TraceTask(long arrivalTime,
                         String taskId,
                         double instructions) {
            this.arrivalTime = arrivalTime;
            this.taskId = taskId;
            this.instructions = instructions;
        }

        public long getArrivalTime() {
            return arrivalTime;
        }

        public String getTaskId() {
            return taskId;
        }

        public double getInstructions() {
            return instructions;
        }
    }

    /**
     * Loads tasks from a CSV file in the resources folder.
     *
     * @param resourcePath path of the CSV resource
     * @return list of tasks ordered by arrival time
     * @throws IOException if the file cannot be read
     */
    public static List<TraceTask> load(String resourcePath)
            throws IOException {

        List<TraceTask> tasks = new ArrayList<>();
        Set<String> taskIds = new HashSet<>();

        InputStream stream =
                TraceLoader.class.getResourceAsStream(resourcePath);

        if (stream == null) {
            throw new IOException(
                    "Trace file not found: " + resourcePath);
        }

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        stream, StandardCharsets.UTF_8))) {

            String header = reader.readLine();

            if (header == null
                    || !header.replace("\uFEFF", "").trim().equals(
                    "arrival_time,task_id,instructions")) {
                throw new IOException("Invalid CSV header");
            }

            String line;
            int lineNumber = 1;

            while ((line = reader.readLine()) != null) {
                lineNumber++;

                if (line.trim().isEmpty()) {
                    continue;
                }

                String[] values = line.split(",", -1);

                if (values.length != 3) {
                    throw new IOException(
                            "Invalid CSV line: " + lineNumber);
                }

                try {
                    long arrivalTime =
                            Long.parseLong(values[0].trim());

                    String taskId = values[1].trim();

                    double instructions =
                            Double.parseDouble(values[2].trim());

                    if (arrivalTime < 0
                            || taskId.isEmpty()
                            || !Double.isFinite(instructions)
                            || instructions <= 0) {
                        throw new IOException(
                                "Invalid task at line: " + lineNumber);
                    }

                    if (!taskIds.add(taskId)) {
                        throw new IOException(
                                "Duplicate task ID: " + taskId);
                    }

                    tasks.add(new TraceTask(
                            arrivalTime, taskId, instructions));

                } catch (NumberFormatException e) {
                    throw new IOException(
                            "Invalid number at line: " + lineNumber, e);
                }
            }
        }

        // Order tasks by their arrival times.
        tasks.sort(Comparator.comparingLong(
                TraceTask::getArrivalTime));

        return tasks;
    }
}
