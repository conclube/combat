package com.example.combat.condition;

import net.kyori.adventure.text.format.TextColor;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Assigns compact shader IDs ({@code 1..63}) to registered {@link ColorFlow} animations and
 * generates the GLSL {@code evaluateColorFlow(int flowId, float screenX)} function injected into
 * {@code assets/minecraft/shaders/core/text.vsh} when the server resource pack is built.
 */
public final class ColorFlowRegistry {

    public static final int MAX_FLOWS = 63;

    private static final Map<ColorFlow, Integer> FLOW_TO_ID = new LinkedHashMap<>();

    private ColorFlowRegistry() {
    }

    public static synchronized int register(@NotNull ColorFlow flow) {
        Integer existing = FLOW_TO_ID.get(flow);
        if (existing != null) {
            return existing;
        }
        int nextId = FLOW_TO_ID.size() + 1;
        if (nextId > MAX_FLOWS) {
            throw new IllegalStateException("Maximum of " + MAX_FLOWS + " distinct ColorFlows exceeded.");
        }
        FLOW_TO_ID.put(flow, nextId);
        return nextId;
    }

    /**
     * Generates GLSL 330 top-level color tables and {@code vec3 evaluateColorFlow(int flowId, float screenX)}
     * for all registered {@link ColorFlow} cycles.
     */
    public static synchronized @NotNull String generateGlsl() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<ColorFlow, Integer> entry : FLOW_TO_ID.entrySet()) {
            ColorFlow flow = entry.getKey();
            int id = entry.getValue();
            List<TextColor> colors = flow.colors();
            int n = colors.size();

            sb.append("const vec3 COLOR_FLOW_").append(id)
                .append("[").append(n).append("] = vec3[").append(n).append("](\n");
            for (int i = 0; i < n; i++) {
                TextColor c = colors.get(i);
                sb.append(String.format(
                    Locale.ROOT,
                    "    vec3(%.6f, %.6f, %.6f)%s\n",
                    c.red() / 255.0,
                    c.green() / 255.0,
                    c.blue() / 255.0,
                    i + 1 < n ? "," : ""
                ));
            }
            sb.append(");\n");
        }

        sb.append("vec3 evaluateColorFlow(int flowId, float screenX) {\n");
        for (Map.Entry<ColorFlow, Integer> entry : FLOW_TO_ID.entrySet()) {
            ColorFlow flow = entry.getKey();
            int id = entry.getValue();
            int n = flow.colors().size();
            double spatialCyclesPerPx = 1.0 / flow.wavelengthPixels();
            double cyclesPerWrap = flow.cyclesPerGameTimeWrap();

            sb.append("    if (flowId == ").append(id).append(") {\n");
            sb.append(String.format(
                Locale.ROOT,
                "        float u = fract(screenX * %.6f - fract(GameTime * %.1f));\n",
                spatialCyclesPerPx,
                cyclesPerWrap
            ));
            sb.append(String.format(Locale.ROOT, "        float scaled = u * %.1f;\n", (double) n));
            sb.append("        int idx0 = int(floor(scaled)) % ").append(n).append(";\n");
            sb.append("        int idx1 = (idx0 + 1) % ").append(n).append(";\n");
            sb.append("        float t = fract(scaled);\n");
            sb.append("        float s = t * t * (3.0 - 2.0 * t);\n");
            sb.append("        return mix(COLOR_FLOW_").append(id).append("[idx0], COLOR_FLOW_")
                .append(id).append("[idx1], s);\n");
            sb.append("    }\n");
        }
        sb.append("    return vec3(1.0);\n");
        sb.append("}\n");
        return sb.toString();
    }
}
