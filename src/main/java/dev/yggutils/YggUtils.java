package dev.yggutils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarFile;

public class YggUtils {

    private static final String CONFIG_FILE = "YggUtils.yml";

    private static final String META_DIR = "meta";
    private static final String AUTHLIB_PATH = META_DIR + "/authlibinjector.jar";
    private static final String AUTHLIB_VERSION_PATH =
            META_DIR + "/authlibinjector.version";

    private static final String DEFAULT_AUTHSERVER =
            "https://auth.example.com";

    private static final String DEFAULT_SERVERFILE =
            "example.jar";

    private static final boolean DEFAULT_AUTO_RESTART = false;
    private static final boolean DEFAULT_ENABLE_MANUAL_LC = false;

    private static final URI AUTHLIB_RELEASES_API = URI.create(
            "https://api.github.com/repos/yushijinhun/authlib-injector/releases/latest"
    );
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static volatile Process runningProcess;

    private static final AtomicBoolean exitRequested =
            new AtomicBoolean(false);

    public static void main(String[] args) throws Exception {

        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setPrettyFlow(true);

        Yaml yaml = new Yaml(options);

        if (!ensureConfigExists(yaml)) {
            return;
        }

        Map<String, Object> config = loadConfig(yaml);

        boolean enableManualLC = isManualLaunchEnabled(config);
        boolean autoRestart = isAutoRestartEnabled(config);
        List<String> launchCommand;

        if (enableManualLC) {
            launchCommand = parseLaunchCommand(
                    requireString(config, "launchCommand")
            );
        } else {
            String authServer = requireString(config, "authserver");
            String serverFile = requireString(config, "serverfile");

            if (DEFAULT_AUTHSERVER.equals(authServer)
                    || DEFAULT_SERVERFILE.equals(serverFile)) {

                println("[YggUtils] Configuration contains default values.");
                println("[YggUtils] Please edit " + CONFIG_FILE + ".");
                return;
            }

            if (!Files.isRegularFile(Path.of(serverFile))) {
                println("[YggUtils] Server JAR not found: " + serverFile);
                return;
            }

            ensureMetaDir();
            downloadAuthlibIfNeeded();
            launchCommand = List.of(
                    "java",
                    "-javaagent:" + AUTHLIB_PATH + "=" + authServer,
                    "-jar",
                    serverFile,
                    "nogui"
            );
        }

        startConsoleListener();

        while (!exitRequested.get()) {

            Process process = startServer(launchCommand);

            int exitCode;

            try {
                exitCode = process.waitFor();
            } catch (InterruptedException e) {
                process.destroy();
                Thread.currentThread().interrupt();
                break;
            } finally {
                runningProcess = null;
            }

            if (exitCode == 0) {
                break;
            }

            if (!autoRestart) {
                println(
                        "[YggUtils] Auto-restart is disabled. "
                                + "Set autoRestart: true in "
                                + CONFIG_FILE
                                + " to enable it."
                );
                break;
            }

            println(
                    "[YggUtils] Server exited with code "
                            + exitCode
                            + "."
            );

            println(
                    "[YggUtils] Restarting in 3 seconds..."
            );

            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private static boolean ensureConfigExists(Yaml yaml) {

        File configFile = new File(CONFIG_FILE);

        if (configFile.exists()) {
            return true;
        }

        try {

            Map<String, Object> defaults =
                    new LinkedHashMap<>();

            defaults.put(
                    "authserver",
                    DEFAULT_AUTHSERVER
            );

            defaults.put(
                    "serverfile",
                    DEFAULT_SERVERFILE
            );

            defaults.put("enableManualLC", DEFAULT_ENABLE_MANUAL_LC);
            defaults.put("launchCommand", "java -jar example.jar");

            // Dev 1: "Should it resurrect itself?" Dev 2: "Only if asked."
            defaults.put("autoRestart", DEFAULT_AUTO_RESTART);

            try (var writer = Files.newBufferedWriter(
                    configFile.toPath(),
                    StandardCharsets.UTF_8
            )) {

                yaml.dump(defaults, writer);
            }

            println(
                    "[YggUtils] Generated "
                            + CONFIG_FILE
                            + "."
            );

            println(
                    "[YggUtils] Please configure it before starting."
            );

        } catch (IOException e) {

            println(
                    "[YggUtils] Failed to generate config: "
                            + e.getMessage()
            );
        }

        return false;
    }

    private static Map<String, Object> loadConfig(Yaml yaml)
            throws Exception {

        try (FileInputStream fis =
                     new FileInputStream(CONFIG_FILE)) {

            Object loaded = yaml.load(fis);
            if (!(loaded instanceof Map<?, ?> values)) {
                throw new IllegalArgumentException(
                        "Configuration must be a YAML mapping."
                );
            }

            Map<String, Object> config = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : values.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    throw new IllegalArgumentException(
                            "Configuration keys must be strings."
                    );
                }
                config.put(key, entry.getValue());
            }
            return config;
        }
    }

    private static String requireString(
            Map<String, Object> config,
            String key
    ) {
        Object value = config.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(
                    "Configuration value '" + key + "' must be a non-empty string."
            );
        }
        return text.trim();
    }

    static boolean isAutoRestartEnabled(Map<String, Object> config) {
        Object value = config.get("autoRestart");
        if (value == null && !config.containsKey("autoRestart")) {
            return DEFAULT_AUTO_RESTART;
        }
        if (!(value instanceof Boolean enabled)) {
            throw new IllegalArgumentException(
                    "Configuration value 'autoRestart' must be true or false."
            );
        }
        return enabled;
    }

    static boolean isManualLaunchEnabled(Map<String, Object> config) {
        Object value = config.get("enableManualLC");
        if (value == null && !config.containsKey("enableManualLC")) {
            return DEFAULT_ENABLE_MANUAL_LC;
        }
        if (!(value instanceof Boolean enabled)) {
            throw new IllegalArgumentException(
                    "Configuration value 'enableManualLC' must be true or false."
            );
        }
        return enabled;
    }

    static List<String> parseLaunchCommand(String command) {
        List<String> arguments = new ArrayList<>();
        StringBuilder argument = new StringBuilder();
        char quote = 0;
        boolean escaped = false;
        boolean argumentStarted = false;

        for (char character : command.toCharArray()) {
            if (escaped) {
                argument.append(character);
                escaped = false;
                argumentStarted = true;
            } else if (character == '\\' && quote != '\'') {
                escaped = true;
                argumentStarted = true;
            } else if (quote != 0) {
                if (character == quote) {
                    quote = 0;
                } else {
                    argument.append(character);
                }
                argumentStarted = true;
            } else if (character == '"' || character == '\'') {
                quote = character;
                argumentStarted = true;
            } else if (Character.isWhitespace(character)) {
                if (argumentStarted) {
                    arguments.add(argument.toString());
                    argument.setLength(0);
                    argumentStarted = false;
                }
            } else {
                argument.append(character);
                argumentStarted = true;
            }
        }

        if (escaped || quote != 0) {
            throw new IllegalArgumentException(
                    "Configuration value 'launchCommand' contains an unfinished escape or quote."
            );
        }
        if (argumentStarted) {
            arguments.add(argument.toString());
        }
        if (arguments.isEmpty()) {
            throw new IllegalArgumentException(
                    "Configuration value 'launchCommand' must be a non-empty command."
            );
        }
        return List.copyOf(arguments);
    }

    private static void startConsoleListener() {

        Thread thread = new Thread(() -> {

            try (
                    BufferedReader console =
                            new BufferedReader(
                                    new InputStreamReader(
                                            System.in,
                                            StandardCharsets.UTF_8
                                    )
                            )
            ) {

                String line;

                while ((line = console.readLine()) != null) {

                    Process process = runningProcess;

                    if (process == null) {
                        continue;
                    }

                    try {

                        OutputStream os =
                                process.getOutputStream();

                        synchronized (os) {

                            os.write(
                                    (line + "\n")
                                            .getBytes(
                                                    StandardCharsets.UTF_8
                                            )
                            );

                            os.flush();
                        }

                    } catch (IOException ignored) {
                    }
                }

                exitRequested.set(true);

            } catch (IOException ignored) {

                exitRequested.set(true);
            }

        }, "YggUtils-ConsoleForwarder");

        thread.setDaemon(true);
        thread.start();
    }

    private static Process startServer(List<String> command)
            throws IOException {

        ProcessBuilder pb = new ProcessBuilder(command);

        pb.redirectErrorStream(true);

        Process process = pb.start();

        runningProcess = process;

        Thread outputThread =
                new Thread(
                        () -> pipeServerOutput(process),
                        "YggUtils-ServerOutput"
                );

        outputThread.setDaemon(true);
        outputThread.start();

        return process;
    }

    private static void pipeServerOutput(Process process) {

        try (
                BufferedReader reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        process.getInputStream(),
                                        StandardCharsets.UTF_8
                                )
                        )
        ) {

            String line;

            while ((line = reader.readLine()) != null) {

                System.out.println(line);
            }

        } catch (IOException ignored) {
        }
    }

    private static void ensureMetaDir() throws IOException {
        Files.createDirectories(Path.of(META_DIR));
    }

    private static void downloadAuthlibIfNeeded() throws IOException {
        Path jarPath = Path.of(AUTHLIB_PATH);
        Path versionPath = Path.of(AUTHLIB_VERSION_PATH);
        AuthlibRelease release;

        try {
            release = fetchLatestAuthlibRelease();
        } catch (IOException e) {
            if (Files.isRegularFile(jarPath) && Files.size(jarPath) > 0) {
                println(
                        "[YggUtils] Could not check for the latest Authlib Injector release: "
                                + e.getMessage()
                                + ". Using the cached JAR."
                );
                return;
            }
            throw e;
        }

        if (Files.isRegularFile(jarPath)
                && Files.size(jarPath) > 0
                && Files.isRegularFile(versionPath)
                && Files.readString(versionPath, StandardCharsets.UTF_8)
                        .trim()
                        .equals(release.tag())) {
            println(
                    "[YggUtils] Authlib Injector "
                            + release.tag()
                            + " is up to date."
            );
            return;
        }

        Path temporaryJar = Files.createTempFile(
                Path.of(META_DIR),
                "authlibinjector-",
                ".jar"
        );
        try {
            HttpRequest request = HttpRequest.newBuilder(release.assetUrl())
                    .timeout(Duration.ofMinutes(2))
                    .header("User-Agent", "YggUtils")
                    .header("Accept", "application/octet-stream")
                    .GET()
                    .build();
            HttpResponse<Path> response = HTTP_CLIENT.send(
                    request,
                    HttpResponse.BodyHandlers.ofFile(temporaryJar)
            );

            if (response.statusCode() != 200) {
                throw new IOException(
                        "Authlib Injector download returned HTTP "
                                + response.statusCode()
                );
            }
            if (Files.size(temporaryJar) == 0) {
                throw new IOException("Authlib Injector download was empty.");
            }
            try (JarFile ignored = new JarFile(temporaryJar.toFile())) {
                // Do not replace a working agent with an error page.
            }

            try {
                Files.move(
                        temporaryJar,
                        jarPath,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING
                );
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(
                        temporaryJar,
                        jarPath,
                        StandardCopyOption.REPLACE_EXISTING
                );
            }
            Files.writeString(
                    versionPath,
                    release.tag(),
                    StandardCharsets.UTF_8
            );
            println(
                    "[YggUtils] Downloaded Authlib Injector "
                            + release.tag()
                            + "."
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Authlib Injector download was interrupted.", e);
        } finally {
            Files.deleteIfExists(temporaryJar);
        }
    }

    private static AuthlibRelease fetchLatestAuthlibRelease()
            throws IOException {
        HttpRequest request = HttpRequest.newBuilder(AUTHLIB_RELEASES_API)
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "YggUtils")
                .GET()
                .build();

        try {
            HttpResponse<String> response = HTTP_CLIENT.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            if (response.statusCode() != 200) {
                throw new IOException(
                        "GitHub latest-release lookup returned HTTP "
                                + response.statusCode()
                );
            }

            JsonNode release = JSON.readTree(response.body());
            String tag = release.path("tag_name").asText();
            if (tag.isBlank()) {
                throw new IOException("Latest release has no tag name.");
            }
            return new AuthlibRelease(
                    tag,
                    findAuthlibAssetUrl(release, tag)
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(
                    "Authlib Injector release lookup was interrupted.",
                    e
            );
        }
    }

    static URI findAuthlibAssetUrl(JsonNode release, String tag)
            throws IOException {
        JsonNode assets = release.path("assets");
        if (!assets.isArray()) {
            throw new IOException("Latest release has no asset list.");
        }

        String version = tag.startsWith("v") ? tag.substring(1) : tag;
        String expectedName = "authlib-injector-" + version + ".jar";
        List<JsonNode> candidates = new ArrayList<>();

        for (JsonNode asset : assets) {
            String name = asset.path("name").asText();
            if (name.equalsIgnoreCase(expectedName)) {
                return assetDownloadUrl(asset);
            }
            String normalizedName = name.toLowerCase(Locale.ROOT);
            if ((normalizedName.equals("authlib-injector.jar")
                    || normalizedName.startsWith("authlib-injector-"))
                    && normalizedName.endsWith(".jar")
                    && !normalizedName.endsWith("-sources.jar")
                    && !normalizedName.endsWith("-javadoc.jar")) {
                candidates.add(asset);
            }
        }

        if (candidates.size() == 1) {
            return assetDownloadUrl(candidates.get(0));
        }
        throw new IOException(
                candidates.isEmpty()
                        ? "Latest release does not contain an Authlib Injector JAR."
                        : "Latest release contains multiple Authlib Injector JARs."
        );
    }

    private static URI assetDownloadUrl(JsonNode asset) throws IOException {
        String downloadUrl = asset.path("browser_download_url").asText();
        try {
            URI uri = URI.create(downloadUrl);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || !"github.com".equalsIgnoreCase(uri.getHost())) {
                throw new IOException(
                        "Authlib Injector asset URL is not a GitHub HTTPS URL."
                );
            }
            return uri;
        } catch (IllegalArgumentException e) {
            throw new IOException("Latest release contains an invalid asset URL.", e);
        }
    }

    private record AuthlibRelease(String tag, URI assetUrl) {}

    private static void println(String text) {
        System.out.println(text);
    }
}
