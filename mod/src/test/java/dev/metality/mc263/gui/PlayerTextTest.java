package dev.metality.mc263.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class PlayerTextTest {
    /** Text written directly in the code shows in one language whatever the player chose. */
    @Test
    void everyMessageComesFromTheLanguageFiles() throws IOException {
        Pattern literal = Pattern.compile("\"(?:[^\"\\\\]|\\\\.)*\\p{IsHan}(?:[^\"\\\\]|\\\\.)*\"");
        List<String> found = new ArrayList<>();
        try (var files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                int number = 0;
                for (String line : Files.readAllLines(file)) {
                    number++;
                    String text = line.strip();
                    if (!text.startsWith("*") && !text.startsWith("/") && literal.matcher(text.replaceAll("//.*", "")).find())
                        found.add(file.getFileName() + ":" + number);
                }
            }
        }
        assertEquals(List.of(), found);
    }

    @Test
    void everyLanguageHasTheSameKeys() throws IOException {
        Path lang = Path.of("src/main/resources/assets/metality/lang");
        var english = JsonParser.parseString(Files.readString(lang.resolve("en_us.json"))).getAsJsonObject().keySet();
        for (String other : List.of("zh_tw", "zh_cn"))
            assertEquals(english, JsonParser.parseString(Files.readString(lang.resolve(other + ".json"))).getAsJsonObject().keySet(), other);
    }
}
