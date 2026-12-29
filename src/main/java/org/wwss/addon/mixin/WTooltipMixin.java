package org.wwss.addon.mixin;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.WTooltip;
import meteordevelopment.meteorclient.utils.Utils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Gives tooltips a maximum width so long descriptions wrap.
 *
 * <p>Meteor's {@code WTooltip.init} creates a plain label with no width
 * limit, so a long setting description (especially a Chinese one, which
 * the original wrapping cannot break) renders as one line wider than the
 * screen and is clipped. Creating the label with a max width makes it a
 * multi-line label instead; {@link WMultiLabelMixin} handles the CJK
 * wrapping.
 */
@Mixin(value = WTooltip.class, remap = false)
public abstract class WTooltipMixin {
    @Redirect(
        method = "init",
        at = @At(
            value = "INVOKE",
            target = "Lmeteordevelopment/meteorclient/gui/GuiTheme;label(Ljava/lang/String;)Lmeteordevelopment/meteorclient/gui/widgets/WLabel;"
        )
    )
    private WLabel wwss$tooltipLabel(GuiTheme theme, String text) {
        return theme.label(text, Utils.getWindowWidth() / 4.0);
    }
}
