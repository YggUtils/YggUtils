package dev.yggutils;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YggUtilsTest {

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
}
