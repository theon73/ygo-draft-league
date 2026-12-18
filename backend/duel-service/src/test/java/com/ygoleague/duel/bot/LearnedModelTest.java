package com.ygoleague.duel.bot;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** The learned bot's board judge in Java (YGO-233) gives what the Python trainer gave. */
class LearnedModelTest {

    @Test
    void reproducesTheTrainer() throws IOException {
        // A 4-unit model the trainer made from 2,000 training duels, with its own test vectors.
        LearnedModel model = LearnedModel.parse(resource("/learned/tiny.json"));
        List<double[]> samples = model.samples();
        assertThat(samples).hasSize(8);
        for (double[] s : samples) assertThat(s[0]).isCloseTo(s[1], within(1e-5));
    }

    @Test
    void theShippedModelReproducesTheTrainer() {
        LearnedModel.shipped("tcg-2008-03").ifPresent(model -> {
            for (double[] s : model.samples()) assertThat(s[0]).isCloseTo(s[1], within(1e-5));
        });
    }

    @Test
    void readsItsInputsByName() {
        // chance = sigmoid((lp.mine - 0.5) / 0.25 - lp.theirs): the inputs found wherever the description puts them.
        String json = model(List.of("lp.theirs", "lp.mine"), new float[]{0, 0.5f}, new float[]{1, 0.25f},
                new float[]{-1, 1}, new float[]{0});
        LearnedModel m = LearnedModel.parse(json);
        float[] features = new float[BoardFeatures.names().size()];
        features[BoardFeatures.names().indexOf("lp.mine")] = 1f;
        features[BoardFeatures.names().indexOf("lp.theirs")] = 0.5f;
        assertThat(m.chance(features)).isCloseTo(1 / (1 + Math.exp(-(2 - 0.5))), within(1e-6));
    }

    @Test
    void refusesAModelThatReadsANumberNoLongerDescribed() {
        String json = model(List.of("lp.mine", "gone"), new float[]{0, 0}, new float[]{1, 1}, new float[]{1, 1}, new float[]{0});
        assertThatThrownBy(() -> LearnedModel.parse(json)).hasMessageContaining("'gone'");
    }

    /** A model with no hidden layer: inputs, their mean and spread, one layer's weights and bias. */
    private static String model(List<String> inputs, float[] mean, float[] std, float[] weights, float[] bias) {
        return """
                {"inputs": [%s], "mean": "%s", "std": "%s",
                 "layers": [{"in": %d, "out": 1, "weights": "%s", "bias": "%s"}]}
                """.formatted(String.join(",", inputs.stream().map(n -> "\"" + n + "\"").toList()), b64(mean), b64(std),
                inputs.size(), b64(weights), b64(bias));
    }

    private static String b64(float[] f) {
        ByteBuffer b = ByteBuffer.allocate(4 * f.length).order(ByteOrder.LITTLE_ENDIAN);
        for (float x : f) b.putFloat(x);
        return Base64.getEncoder().encodeToString(b.array());
    }

    private static String resource(String path) throws IOException {
        try (var in = LearnedModelTest.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
