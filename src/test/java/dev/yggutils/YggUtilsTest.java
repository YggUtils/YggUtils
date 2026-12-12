package dev.yggutils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YggUtilsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void autoRestartIsDisabledWhenMissingFromExistingConfiguration() {
        assertFalse(YggUtils.isAutoRestartEnabled(Map.of(
                "authserver", "https://auth.example.net",
                "serverfile", "server.jar"
        )));
    }

    @Test
    void autoRestartCanBeEnabledExplicitly() {
        assertTrue(YggUtils.isAutoRestartEnabled(Map.of("autoRestart", true)));
    }

    @Test
    void autoRestartMustBeConfiguredAsABoolean() {
        assertThrows(
                IllegalArgumentException.class,
                () -> YggUtils.isAutoRestartEnabled(Map.of("autoRestart", "yes"))
        );
    }

    @Test
    void latestReleaseSelectsTheJarMatchingItsTag() throws IOException {
        JsonNode release = JSON.readTree("""
                {
                  "assets": [
                    {
                      "name": "authlib-injector-1.2.8-sources.jar",
                      "browser_download_url": "https://github.com/yushijinhun/authlib-injector/releases/download/v1.2.8/authlib-injector-1.2.8-sources.jar"
                    },
                    {
                      "name": "authlib-injector-1.2.8.jar",
                      "browser_download_url": "https://github.com/yushijinhun/authlib-injector/releases/download/v1.2.8/authlib-injector-1.2.8.jar"
                    }
                  ]
                }
                """);

        assertEquals(
                URI.create("https://github.com/yushijinhun/authlib-injector/releases/download/v1.2.8/authlib-injector-1.2.8.jar"),
                YggUtils.findAuthlibAssetUrl(release, "v1.2.8")
        );
    }

    @Test
    void latestReleaseMustContainOneMatchingJar() throws IOException {
        JsonNode release = JSON.readTree("{\"assets\": []}");

        assertThrows(
                IOException.class,
                () -> YggUtils.findAuthlibAssetUrl(release, "v1.2.8")
        );
    }

    @Test
    void latestReleaseCanUseAnUnversionedJarAsset() throws IOException {
        JsonNode release = JSON.readTree("""
                {
                  "assets": [
                    {
                      "name": "authlib-injector.jar",
                      "browser_download_url": "https://github.com/yushijinhun/authlib-injector/releases/download/latest/authlib-injector.jar"
                    }
                  ]
                }
                """);

        assertEquals(
                URI.create("https://github.com/yushijinhun/authlib-injector/releases/download/latest/authlib-injector.jar"),
                YggUtils.findAuthlibAssetUrl(release, "custom-latest-tag")
        );
    }
}
