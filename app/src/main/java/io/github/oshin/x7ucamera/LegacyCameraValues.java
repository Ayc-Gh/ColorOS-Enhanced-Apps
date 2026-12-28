// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

/** Read the old module-owned defaults without opening a writable host preference store. */
final class LegacyCameraValues {
    private static final String NAME = "com.oplus.camera_preferences_x7u_unlock.xml";
    private static final int MAX_BYTES = 16 * 1024;
    private final ConcurrentHashMap<String, Optional<Object>> defaults = new ConcurrentHashMap<>();
    private final String dataDir;

    LegacyCameraValues(String dataDir) {
        this.dataDir = dataDir;
    }

    Object read(String key, Object expectedType) {
        if (dataDir == null || dataDir.isBlank() || key == null || !CameraSessionKeys.LEGACY.contains(key)
                || !(expectedType instanceof Class<?> type)) return null;
        Object value = defaults.computeIfAbsent(key, this::load).orElse(null);
        if (type.isInstance(value) || (type == int.class && value instanceof Integer)
                || (type == boolean.class && value instanceof Boolean)
                || (type == long.class && value instanceof Long)
                || (type == float.class && value instanceof Float)) return value;
        return null;
    }

    private Optional<Object> load(String key) {
        try {
            var file = Paths.get(dataDir, "shared_prefs", NAME);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
            byte[] bytes;
            try (var input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                bytes = input.readNBytes(MAX_BYTES + 1);
            }
            if (bytes.length > MAX_BYTES) return Optional.empty();
            var xml = new String(bytes, StandardCharsets.UTF_8);
            // Android preference values need no markup declarations or external entities.
            if (xml.contains("<!")) return Optional.empty();
            var factory = DocumentBuilderFactory.newInstance();
            factory.setExpandEntityReferences(false);
            var builder = factory.newDocumentBuilder();
            var root = builder.parse(new InputSource(new StringReader(xml))).getDocumentElement();
            if (!"map".equals(root.getTagName())) return Optional.empty();
            for (var row = root.getFirstChild(); row != null; row = row.getNextSibling()) {
                if (!(row instanceof Element item) || !key.equals(item.getAttribute("name"))) continue;
                String value = item.getAttribute("value");
                return Optional.ofNullable(switch (item.getTagName()) {
                    case "string" -> item.getTextContent();
                    case "int" -> Integer.valueOf(value);
                    case "long" -> Long.valueOf(value);
                    case "float" -> Float.valueOf(value);
                    case "boolean" -> "true".equals(value) || "false".equals(value) ? Boolean.valueOf(value) : null;
                    default -> null;
                });
            }
        } catch (Exception | LinkageError ignored) {
            // Unavailable or incompatible old data must not disable any working interface.
        }
        return Optional.empty();
    }
}
