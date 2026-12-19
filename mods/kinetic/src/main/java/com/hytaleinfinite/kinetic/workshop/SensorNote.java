package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
import javax.annotation.Nullable;

/** Keep the original control fields, followed by a bounded filter sample. A stored empty sample clears the filter. */
record SensorNote(@Nullable ItemStack sample) {
    private static final int MAX = 12_240;

    @Nullable static int[] capture(int[] fields, @Nullable ItemStack sample) {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            HandlingFilter.writeSample(out, sample);
            if (!ItemStack.isEmpty(sample) && FluidContainers.SAMPLE.equals(sample.getItemId())) {
                out.writeUTF(FluidContainers.fluid(sample));
            }
            return append(fields, bytes.toByteArray());
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    @Nullable static int[] append(int[] fields, byte[] bytes) {
        if (bytes.length < 1 || bytes.length > MAX) return null;
        int[] result = Arrays.copyOf(fields, fields.length + bytes.length);
        for (int i = 0; i < bytes.length; i++) result[i + fields.length] = bytes[i] & 255;
        return result;
    }

    private static byte[] bytes(int[] note, int offset) {
        int length = note.length - offset;
        if (length <= 0 || length > MAX) throw new IllegalArgumentException("Bad sample length");
        byte[] result = new byte[length];
        for (int i = 0; i < length; i++) {
            int value = note[i + offset];
            if (value < 0 || value > 255) throw new IllegalArgumentException("Bad sample");
            result[i] = (byte) value;
        }
        return result;
    }

    static String encode(int[] note, int offset) {
        return Base64.getEncoder().encodeToString(bytes(note, offset));
    }

    @Nullable static SensorNote read(int[] note, int offset) {
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes(note, offset)))) {
            var example = HandlingFilter.readSample(in);
            if (example != null && FluidContainers.SAMPLE.equals(example.getItemId())) {
                String liquid = in.readUTF();
                if (!liquid.isEmpty()) {
                    example = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), liquid);
                    if (example == null || !FluidContainers.SAMPLE.equals(example.getItemId())) return null;
                }
            }
            return in.read() == -1 ? new SensorNote(example) : null;
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    String label() {
        if (ItemStack.isEmpty(sample)) return "Any";
        if (RoutingTools.card(sample)) return HandlingFilter.read(sample).describe();
        String liquid = FluidContainers.fluid(sample);
        return liquid.isEmpty() ? sample.getItemId().replace('_', ' ') : FluidContainers.name(liquid);
    }
}
