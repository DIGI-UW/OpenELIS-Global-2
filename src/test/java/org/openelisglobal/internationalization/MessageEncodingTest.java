package org.openelisglobal.internationalization;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * UTF-8 text saved through the wrong encoding reaches the user garbled: "é"
 * becomes "Ã©", or is lost and replaced by "\uFFFD".
 */
public class MessageEncodingTest {

    /**
     * "Â" is only garbled when another symbol follows it, so "Âge" is accepted. The
     * other alternatives are control characters, lost letters, and escapes shown as
     * plain text.
     */
    private static final Pattern GARBLED = Pattern.compile("[\\u00C2\\u00C3][\\u0080-\\u00BF]" // é read as two letters
            + "|[\\u0000-\\u0008\\u000E-\\u001F\\u007F-\\u009F]" // control characters
            + "|\\uFFFD|\\u00EF\\u00BF\\u00BD" // lost letters
            + "|u00[0-9A-Fa-f]{2}"); // escapes shown as text

    @Test
    public void frenchMessagesAreNotGarbled() throws Exception {
        List<String> garbled = new ArrayList<>();
        load(new Properties() {
            // Sees every entry, including those a later duplicate key replaces
            @Override
            public synchronized Object put(Object key, Object value) {
                if (GARBLED.matcher(value.toString()).find()) {
                    garbled.add(key.toString());
                }
                return super.put(key, value);
            }
        });
        assertTrue("garbled French messages: " + garbled, garbled.isEmpty());
    }

    @Test
    public void frenchAccentsAreReadCorrectly() throws Exception {
        Properties messages = load(new Properties());
        assertEquals("R\u00E9sistance aux antimicrobiens", messages.getProperty("test.antimicrobialResistance"));
        assertEquals("\u00C2ge", messages.getProperty("patient.age"));
    }

    private static Properties load(Properties properties) throws Exception {
        try (InputStream in = MessageEncodingTest.class.getClassLoader()
                .getResourceAsStream("languages/message_fr.properties")) {
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return properties;
    }
}
