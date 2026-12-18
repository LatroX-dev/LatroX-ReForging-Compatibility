package net.latrox.reforging.resources;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;

/** Complete an exact original Placer resource in memory; no upstream asset is bundled. */
public final class PlacerResourceAdapter {
    public static final String ID = "infinity_nexus_mod:placer";
    public static final String SHA = "deec75ccc1b619c2bfe4a6037890e47f8770d6abea5b65cb70b956518c3ae5c8";
    private static final Pattern VARIANT = Pattern.compile(
        "\"facing=(north|east|south|west|up|down),lit=([0-8]),rot=([0-3])\"\\s*:\\s*(\\{[^{}]*\\})");

    public static Reader blockstate(Reader reader, String id) throws IOException {
        if (!ID.equals(id)) return reader;
        StringWriter buffer = new StringWriter();
        reader.transferTo(buffer);
        String text = buffer.toString();
        if (!ResourceDataAdapter.hash(text.getBytes(StandardCharsets.UTF_8)).equals(SHA)) {
            return new StringReader(text);
        }
        Matcher matcher = VARIANT.matcher(text);
        StringBuilder additions = new StringBuilder();
        int originals = 0, added = 0;
        while (matcher.find()) {
            originals++;
            String facing = matcher.group(1), body = matcher.group(4);
            int tier = Integer.parseInt(matcher.group(2));
            int rot = Integer.parseInt(matcher.group(3));
            boolean vertical = facing.equals("up") || facing.equals("down");
            if (!vertical && rot != 0) throw new IOException("Reviewed Placer rotation schema changed");
            // The Placer itself never sets the common machine active bit (+9).
            // Render these declared fallback states with the same tier body, without inventing an active texture.
            append(additions, facing, tier + 9, rot, body); added++;
            if (!vertical) {
                // Horizontal placement explicitly uses rot=0; facing already carries its complete orientation.
                for (int extra = 1; extra <= 3; extra++) {
                    append(additions, facing, tier, extra, body);
                    append(additions, facing, tier + 9, extra, body);
                    added += 2;
                }
            }
        }
        if (originals != 108 || added != 324) throw new IOException("Reviewed Placer variant count changed");
        int rootEnd = text.lastIndexOf('}');
        int variantsEnd = text.lastIndexOf('}', rootEnd - 1);
        if (variantsEnd < 0) throw new IOException("Reviewed Placer variants object missing");
        return new StringReader(text.substring(0, variantsEnd) + additions + text.substring(variantsEnd));
    }

    private static void append(StringBuilder out, String facing, int lit, int rot, String body) {
        out.append(",\n\"facing=").append(facing).append(",lit=").append(lit)
            .append(",rot=").append(rot).append("\":").append(body);
    }
}
