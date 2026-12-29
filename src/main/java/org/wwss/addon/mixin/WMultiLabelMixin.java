package org.wwss.addon.mixin;

import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.WMultiLabel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

/**
 * Makes multi-line labels wrap CJK text.
 *
 * <p>Meteor's {@code WMultiLabel.onCalculateSize} wraps only on spaces, so a
 * Chinese description (no spaces) becomes one unwrappable "word": the label
 * width grows to the full single-line width, the module window stretches
 * past the screen, controls are pushed right and the description itself is
 * clipped. This overwrite keeps the original behaviour for space-separated
 * text but also allows a line break before/after any CJK character, which
 * is how CJK text normally wraps.
 */
@Mixin(value = WMultiLabel.class, remap = false)
public abstract class WMultiLabelMixin extends WLabel {
    @Shadow
    protected List<String> lines;

    @Shadow
    protected double maxWidth;

    protected WMultiLabelMixin(String text, boolean title) {
        super(text, title);
    }

    /**
     * @author wwss-addon
     * @reason Wrap CJK text, which has no spaces for the original
     * space-only wrapping to break on.
     */
    @Overwrite
    protected void onCalculateSize() {
        lines.clear();

        double maxLineWidth = 0;

        if (maxWidth == 0) {
            for (String line : text.split("\n")) {
                lines.add(line);
                maxLineWidth = Math.max(maxLineWidth, theme.textWidth(line, line.length(), title));
            }
        } else {
            double maxW = theme.scale(maxWidth);

            for (String paragraph : text.split("\n")) {
                StringBuilder line = new StringBuilder();
                double lineWidth = 0;

                for (String token : tokenize(paragraph)) {
                    double tokenWidth = theme.textWidth(token, token.length(), title);

                    if (lineWidth > 0 && lineWidth + tokenWidth > maxW) {
                        lines.add(line.toString().stripTrailing());
                        maxLineWidth = Math.max(maxLineWidth, lineWidth);
                        line.setLength(0);
                        lineWidth = 0;
                        if (token.equals(" ")) continue;
                    }

                    line.append(token);
                    lineWidth += tokenWidth;
                }

                lines.add(line.toString().stripTrailing());
                maxLineWidth = Math.max(maxLineWidth, lineWidth);
            }
        }

        width = maxLineWidth;
        height = theme.textHeight(title) * lines.size();
    }

    /** Splits into latin words, single spaces and single CJK characters. */
    private static List<String> tokenize(String text) {
        List<String> tokens = new java.util.ArrayList<>();
        StringBuilder word = new StringBuilder();

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);

            if (c == ' ' || isCjk(c)) {
                if (!word.isEmpty()) {
                    tokens.add(word.toString());
                    word.setLength(0);
                }
                tokens.add(String.valueOf(c));
            } else {
                word.append(c);
            }
        }

        if (!word.isEmpty()) tokens.add(word.toString());
        return tokens;
    }

    private static boolean isCjk(char c) {
        return c >= 0x2E80;
    }
}
