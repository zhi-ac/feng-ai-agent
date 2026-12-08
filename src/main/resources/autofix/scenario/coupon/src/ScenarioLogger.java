import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 场景日志工具：把运行日志打印到标准输出
 */
public class ScenarioLogger {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    public static void info(String entry, String message) {
        log(entry, "INFO", message);
    }

    public static void error(String entry, String message) {
        log(entry, "ERROR", message);
    }

    public static void log(String entry, String level, String message) {
        System.out.println(LocalDateTime.now().format(FORMAT) + " " + level + " [" + entry + "] " + message);
    }
}
