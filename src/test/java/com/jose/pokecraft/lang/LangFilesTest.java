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

/**
 * Durante la fase de pruebas solo se mantiene es_es.json: debe contener TODAS las claves de en_us.json (no puede
 * quedar una clave huérfana en inglés) y ningún texto de ninguno de los dos archivos puede estar vacío. en_us.json
 * puede ir por detrás de es_es.json; cuando se retome, vuelve a exigir las mismas claves en ambos.
 */
class LangFilesTest {

    private static JsonObject load(String name) throws IOException {
        try (InputStream in = LangFilesTest.class.getResourceAsStream("/assets/pokecraft/lang/" + name)) {
            assertTrue(in != null, "no existe " + name);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void spanishContainsEveryEnglishKey() throws IOException {
        Set<String> es = new TreeSet<>(load("es_es.json").keySet());
        Set<String> en = new TreeSet<>(load("en_us.json").keySet());

        Set<String> onlyEnglish = new TreeSet<>(en);
        onlyEnglish.removeAll(es);

        assertEquals(Set.of(), onlyEnglish, "claves de en_us.json que faltan en es_es.json");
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
