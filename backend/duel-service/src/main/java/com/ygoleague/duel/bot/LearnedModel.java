package com.ygoleague.duel.bot;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * The learned bot's board judge (YGO-233, Phase 2; design doc "The learned evaluator"): the chance the seat wins from a
 * board, from {@link BoardFeatures}' numbers. A small network trained on the Mac ({@code tools/learned_bot/train.py})
 * and read from its JSON: inputs standardized by the training data's mean and spread, dense layers with ReLU between,
 * a sigmoid at the end. Plain Java, a few microseconds a board; no machine-learning library.
 * <p>
 * The model names its inputs; they're matched to {@link BoardFeatures#names()} by name, so a model trained before a
 * number was added still reads the numbers it knows (a number it names that the description no longer has is an
 * error: retrain). Immutable, so one instance serves every duel.
 */
public final class LearnedModel {

    private final int[] index;        // for each model input, its position in BoardFeatures' numbers
    private final float[] mean, std;
    private final List<float[]> weights = new ArrayList<>();   // [in][out], row-major
    private final List<float[]> biases = new ArrayList<>();
    private final List<int[]> shapes = new ArrayList<>();
    private final JsonNode samples;

    private LearnedModel(JsonNode json, List<String> names) {
        List<String> inputs = new ArrayList<>();
        for (JsonNode n : json.get("inputs")) inputs.add(n.asString());
        index = new int[inputs.size()];
        for (int i = 0; i < index.length; i++) {
            index[i] = names.indexOf(inputs.get(i));
            if (index[i] < 0) throw new IllegalArgumentException("the model reads '" + inputs.get(i)
                    + "', which the board description no longer has: retrain it");
        }
        mean = floats(json.get("mean"));
        std = floats(json.get("std"));
        for (JsonNode l : json.get("layers")) {
            int in = l.get("in").asInt(), out = l.get("out").asInt();
            float[] w = floats(l.get("weights")), b = floats(l.get("bias"));
            if (w.length != in * out || b.length != out) throw new IllegalArgumentException("a layer's sizes don't match");
            weights.add(w);
            biases.add(b);
            shapes.add(new int[]{in, out});
        }
        if (shapes.isEmpty() || shapes.getFirst()[0] != index.length || shapes.getLast()[1] != 1)
            throw new IllegalArgumentException("the layers don't fit the inputs");
        samples = json.path("samples");
    }

    /** A model from its JSON, read against today's board description. */
    public static LearnedModel parse(String json) {
        return new LearnedModel(JsonMapper.builder().build().readTree(json), BoardFeatures.names());
    }

    /** A model shipped in the service's resources ({@code /bot/learned/<name>.json}), or empty when there's none. */
    public static java.util.Optional<LearnedModel> shipped(String name) {
        try (var in = LearnedModel.class.getResourceAsStream("/bot/learned/" + name + ".json")) {
            if (in == null) return java.util.Optional.empty();
            return java.util.Optional.of(parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** The chance the board's seat wins, from {@link BoardFeatures#describe}'s numbers. */
    public double chance(float[] features) {
        float[] x = new float[index.length];
        for (int i = 0; i < x.length; i++) x[i] = (features[index[i]] - mean[i]) / std[i];
        return forward(x);
    }

    private double forward(float[] x) {
        for (int layer = 0; layer < weights.size(); layer++) {
            int in = shapes.get(layer)[0], out = shapes.get(layer)[1];
            float[] w = weights.get(layer), b = biases.get(layer), y = b.clone();
            for (int i = 0; i < in; i++) {
                float xi = x[i];
                if (xi == 0) continue;
                int row = i * out;
                for (int j = 0; j < out; j++) y[j] += xi * w[row + j];
            }
            if (layer < weights.size() - 1) for (int j = 0; j < out; j++) y[j] = Math.max(0, y[j]);
            x = y;
        }
        return 1 / (1 + Math.exp(-x[0]));
    }

    /**
     * The trainer's test vectors (raw inputs in the model's order, and the chance Python gave each), for checking this
     * evaluator reproduces the trainer.
     */
    List<double[]> samples() {
        List<double[]> out = new ArrayList<>();
        for (JsonNode s : samples) {
            float[] raw = floats(s.get("inputs"));
            float[] x = new float[raw.length];
            for (int i = 0; i < x.length; i++) x[i] = (raw[i] - mean[i]) / std[i];
            out.add(new double[]{forward(x), s.get("chance").asDouble()});
        }
        return out;
    }

    private static float[] floats(JsonNode base64) {
        ByteBuffer b = ByteBuffer.wrap(Base64.getDecoder().decode(base64.asString())).order(ByteOrder.LITTLE_ENDIAN);
        float[] f = new float[b.remaining() / 4];
        b.asFloatBuffer().get(f);
        return f;
    }
}
