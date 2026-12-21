package com.magmaguy.elitemobs.integrations.drakes;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class DrakesCustomBossPackTest {

    @Test
    void allBundledBossTemplatesExistAndContainRequiredFields() throws Exception {
        assertEquals(21, DrakesCustomBossPack.BUNDLED_BOSSES.size());
        for (String fileName : DrakesCustomBossPack.BUNDLED_BOSSES) {
            String path = "drakes-mobs/custombosses/" + fileName;
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(in, "Missing resource: " + path);
                String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertTrue(content.contains("isEnabled: true"), fileName);
                assertTrue(content.contains("entityType:"), fileName);
                assertTrue(content.contains("name:"), fileName);
                assertTrue(content.contains("powers:"), fileName);
            }
        }
    }
}
