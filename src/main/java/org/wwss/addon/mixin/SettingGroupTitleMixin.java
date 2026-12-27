package org.wwss.addon.mixin;

import meteordevelopment.meteorclient.gui.DefaultSettingsWidgetFactory;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.containers.WSection;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.settings.SettingGroup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.wwss.addon.translation.MeteorTranslations;

import java.util.List;

/**
 * Shows the translated setting group title in the settings GUI.
 *
 * <p>SettingGroup has no separate title field: its {@code name} is both the
 * display text and the NBT config key (Settings.fromTag matches groups by
 * name), so the name itself must never be mutated. Only the section header
 * text is swapped here, at display time.
 */
@Mixin(value = DefaultSettingsWidgetFactory.class, remap = false)
public abstract class SettingGroupTitleMixin {
    @Redirect(
        method = "group",
        at = @At(
            value = "INVOKE",
            target = "Lmeteordevelopment/meteorclient/gui/GuiTheme;section(Ljava/lang/String;Z)Lmeteordevelopment/meteorclient/gui/widgets/containers/WSection;"
        )
    )
    private WSection wwss$groupSection(GuiTheme theme, String title, boolean expanded,
                                       WVerticalList list, SettingGroup group, String filter, List<?> removeInfoList) {
        return theme.section(MeteorTranslations.groupTitle(group), expanded);
    }
}
