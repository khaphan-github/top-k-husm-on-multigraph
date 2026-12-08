package topk.husm.mg.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Optional result file for {@link MgBenchOne}.
 *
 * <pre>
 *   --out FILE       write the JSON result line to FILE (UTF-8, overwritten)
 *   --out-file FILE  alias for {@code --out}
 *   --out DIR/       an existing directory (or a value ending with '/') gets a generated name
 * </pre>
 */
final class MgReport {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private MgReport() {
    }

    /** Raw {@code --out}/{@code --out-file} value, or {@code null}. */
    static String option(Map<String, String> opt) {
        String value = opt.get("--out");
        if (value == null) value = opt.get("--out-file");
        return value;
    }

    /** True when the user asked for a report file. */
    static boolean requested(Map<String, String> opt) {
        String value = option(opt);
        return value != null && !value.isBlank() && !value.equals("true");
    }

    /**
     * Resolves the report path, creating missing parent directories.
     *
     * <p>A directory target (an existing directory or a value ending with a path separator)
     * produces {@code <prefix>-<dataset>-<timestamp>.txt} inside it.
     *
     * @throws IllegalArgumentException when {@code --out} has no usable value
     */
    static Path resolve(Map<String, String> opt, String prefix, String dataset) throws IOException {
        String raw = option(opt);
        if (raw == null || raw.isBlank() || raw.equals("true")) {
            throw new IllegalArgumentException("--out needs a file or directory path");
        }
        Path path = Path.of(raw);
        boolean directory = raw.endsWith("/") || raw.endsWith("\\")
                || (Files.exists(path) && Files.isDirectory(path));
        if (directory) {
            Files.createDirectories(path);
            path = path.resolve(prefix + "-" + safe(dataset) + "-"
                    + LocalDateTime.now().format(STAMP) + ".txt");
        } else {
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
        }
        return path;
    }

    /** Writes a single block of text (used for the one-line JSON benchmark output). */
    static void write(Path path, String text) throws IOException {
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    private static String safe(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }
}
