package com.pocketmonitor.app.video;

import java.util.ArrayList;
import java.util.List;

/** Built-in filmic looks. Each is a plain curve, saturation and tint recipe written for this app. */
public final class Looks {
    public static final class Look {
        public final String name;
        public final String about;
        private final CubeLut.Mapper mapper;

        Look(String name, String about, CubeLut.Mapper mapper) {
            this.name = name;
            this.about = about;
            this.mapper = mapper;
        }

        public CubeLut build() {
            return CubeLut.generate(name, 33, mapper);
        }

        /**
         * The look applied after a conversion of log footage to normal colour. {@code base} runs first on every
         * colour, so the result takes the flat clip straight to the finished look in one table.
         */
        public CubeLut build(String source, CubeLut.Mapper base, int size) {
            float[] before = new float[3];
            return CubeLut.generate(name + " (" + source + ")", size, rgb -> {
                base.map(rgb);
                System.arraycopy(rgb, 0, before, 0, 3);
                mapper.map(rgb);
                // The conversion already adds colour and contrast, so the look is applied at 75% to keep it natural.
                for (int k = 0; k < 3; k++) {
                    rgb[k] = before[k] + (rgb[k] - before[k]) * 0.75f;
                }
            });
        }
    }

    private static final List<Look> ALL = new ArrayList<>();

    static {
        ALL.add(new Look("Warm film", "Soft contrast, gentle warmth, lifted blacks",
                rgb -> grade(rgb, 0.10f, 0.03f, 0.94f, new float[] {0.02f, 0f, -0.02f},
                        new float[] {0.04f, 0.01f, -0.03f})));
        ALL.add(new Look("Teal and orange", "Cool shadows, warm skin and highlights",
                rgb -> grade(rgb, 0.22f, 0.02f, 1.08f, new float[] {-0.06f, 0.02f, 0.06f},
                        new float[] {0.06f, 0.01f, -0.06f})));
        ALL.add(new Look("Soft fade", "Low contrast, washed, calm",
                rgb -> grade(rgb, -0.12f, 0.07f, 0.82f, new float[] {0.01f, 0.01f, 0.02f},
                        new float[] {0.02f, 0.02f, 0f})));
        ALL.add(new Look("Punchy", "More contrast and colour",
                rgb -> grade(rgb, 0.30f, 0f, 1.25f, new float[3], new float[3])));
        ALL.add(new Look("Cool night", "Blue shadows, calm colour",
                rgb -> grade(rgb, 0.12f, 0.02f, 0.80f, new float[] {-0.03f, 0f, 0.07f},
                        new float[] {-0.02f, 0f, 0.03f})));
        ALL.add(new Look("Vintage", "Faded, warm and a little green in the shadows",
                rgb -> grade(rgb, 0.05f, 0.09f, 0.70f, new float[] {0.03f, 0.04f, -0.02f},
                        new float[] {0.06f, 0.03f, -0.07f})));
        ALL.add(new Look("Vivid", "Rich saturation with extra lift for dull colours",
                rgb -> grade(rgb, 0.20f, 0f, 1.20f, 0.30f, 1f, new float[3], new float[3])));
        ALL.add(new Look("Rich contrast", "Deep blacks, bright highlights, strong colour",
                rgb -> grade(rgb, 0.40f, 0f, 1.14f, 0.20f, 1f, new float[3], new float[3])));
        ALL.add(new Look("Natural pop", "Clean and true, with a little vibrance",
                rgb -> grade(rgb, 0.14f, 0f, 1.06f, 0.45f, 1f, new float[3], new float[3])));
        ALL.add(new Look("Cinematic", "Firm contrast, teal shadows, warm highlights",
                rgb -> grade(rgb, 0.28f, 0.02f, 1.06f, 0.20f, 1f, new float[] {-0.03f, 0.01f, 0.04f},
                        new float[] {0.04f, 0.015f, -0.03f})));
        ALL.add(new Look("Bright and airy", "Light, clean and gently colourful",
                rgb -> grade(rgb, 0.06f, 0.04f, 1.08f, 0.30f, 1.08f, new float[3],
                        new float[] {0.02f, 0.01f, 0f})));
        ALL.add(new Look("Golden hour", "Warm sunlit glow with strong colour",
                rgb -> grade(rgb, 0.22f, 0.01f, 1.18f, 0.30f, 1f, new float[] {0.02f, 0f, -0.02f},
                        new float[] {0.08f, 0.03f, -0.07f})));
        ALL.add(new Look("Moody dark", "Darker, deep blue shadows, controlled colour",
                rgb -> grade(rgb, 0.34f, 0f, 0.96f, 0.15f, 0.90f, new float[] {-0.03f, 0f, 0.06f},
                        new float[] {-0.01f, 0f, 0.02f})));
        ALL.add(new Look("HDR pop", "Punchy detail and colour with strong vibrance",
                rgb -> grade(rgb, 0.18f, 0f, 1.22f, 0.55f, 1.03f, new float[3], new float[3])));
        ALL.add(new Look("Black and white", "Monochrome with a gentle contrast curve",
                rgb -> grade(rgb, 0.18f, 0f, 0f, new float[3], new float[3])));
    }

    private Looks() {
    }

    public static List<Look> all() {
        return ALL;
    }

    public static Look find(String name) {
        for (Look look : ALL) {
            if (look.name.equals(name)) {
                return look;
            }
        }
        return null;
    }

    /**
     * @param contrast   -0.5..0.5, an S-curve around the middle grey
     * @param lift       raises the blacks
     * @param saturation 1 leaves colour alone, 0 is grey
     * @param shadow     red, green, blue added in the dark parts
     * @param highlight  red, green, blue added in the bright parts
     */
    static void grade(float[] rgb, float contrast, float lift, float saturation, float[] shadow,
            float[] highlight) {
        grade(rgb, contrast, lift, saturation, 0f, 1f, shadow, highlight);
    }

    /**
     * @param vibrance 0..1, lifts dull colours more than ones that are already strong
     * @param gain     brightness multiplier before the curve (1 leaves it alone)
     */
    static void grade(float[] rgb, float contrast, float lift, float saturation, float vibrance, float gain,
            float[] shadow, float[] highlight) {
        for (int k = 0; k < 3; k++) {
            float v = Math.min(1f, Math.max(0f, rgb[k] * gain));
            float curved = v + contrast * 4f * v * (1 - v) * (v - 0.5f);
            rgb[k] = curved * (1 - lift) + lift;
        }
        float luma = 0.2126f * rgb[0] + 0.7152f * rgb[1] + 0.0722f * rgb[2];
        float inShadow = (1 - luma) * (1 - luma);
        float inLight = luma * luma;
        float strongest = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
        float weakest = Math.min(rgb[0], Math.min(rgb[1], rgb[2]));
        float chroma = strongest <= 0f ? 0f : (strongest - weakest) / strongest;
        float amount = saturation * (1f + vibrance * (1f - chroma));
        for (int k = 0; k < 3; k++) {
            rgb[k] = luma + (rgb[k] - luma) * amount;
            rgb[k] += shadow[k] * inShadow + highlight[k] * inLight;
        }
    }

    /**
     * A basic conversion of DJI D-Log footage to normal colour, from the published D-Log curve: the curve is
     * undone, the highlights are rolled off gently and the standard display curve is applied. It does not
     * carry DJI's colour-space matrix, so a little saturation is added instead. It is not an official DJI table.
     */
    public static void dlogToRec709(float[] rgb) {
        for (int k = 0; k < 3; k++) {
            float y = rgb[k];
            float linear = y <= 0.14f ? (y - 0.0929f) / 6.025f
                    : ((float) Math.pow(10.0, (y - 0.584555) / 0.256663) - 0.0108f) / 0.9892f;
            linear = Math.max(0f, linear);
            if (linear > 0.8f) {
                linear = 0.8f + 0.2f * (1f - (float) Math.exp(-(linear - 0.8f) / 0.2f));
            }
            rgb[k] = linear <= 0.0031308f ? 12.92f * linear
                    : 1.055f * (float) Math.pow(linear, 1 / 2.4) - 0.055f;
        }
        grade(rgb, 0.10f, 0f, 1.12f, new float[3], new float[3]);
    }
}
