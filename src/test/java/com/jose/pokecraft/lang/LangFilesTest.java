package com.jose.pokecraft.lang;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** es_es.json y en_us.json deben tener exactamente las mismas claves y ningún texto vacío. */
class LangFilesTest {

    private static JsonObject load(String name) throws IOException {
        try (InputStream in = LangFilesTest.class.getResourceAsStream("/assets/pokecraft/lang/" + name)) {
            assertTrue(in != null, "no existe " + name);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void bothLanguagesHaveTheSameKeys() throws IOException {
        Set<String> es = new TreeSet<>(load("es_es.json").keySet());
        Set<String> en = new TreeSet<>(load("en_us.json").keySet());

        Set<String> onlySpanish = new TreeSet<>(es);
        onlySpanish.removeAll(en);
        Set<String> onlyEnglish = new TreeSet<>(en);
        onlyEnglish.removeAll(es);

        assertEquals(Set.of(), onlySpanish, "claves solo en es_es.json");
        assertEquals(Set.of(), onlyEnglish, "claves solo en en_us.json");
    }

    @Test
    void noTranslationIsEmpty() throws IOException {
        for (String file : new String[]{"es_es.json", "en_us.json"}) {
            JsonObject json = load(file);
            for (String key : json.keySet()) {
                assertTrue(!json.get(key).getAsString().isBlank(), file + ": texto vacío en " + key);
            }
        }
    }
}
