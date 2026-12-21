package org.wwss.addon.mixin;

import meteordevelopment.meteorclient.settings.Setting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Lets the translation system swap a setting's display strings.
 * Only title/description are touched; name stays as the config key.
 */
@Mixin(value = Setting.class, remap = false)
public interface SettingTitleAccessor {
    @Mutable
    @Accessor("title")
    void wwss$setTitle(String title);

    @Mutable
    @Accessor("description")
    void wwss$setDescription(String description);
}
