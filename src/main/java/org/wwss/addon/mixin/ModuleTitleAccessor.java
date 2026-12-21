package org.wwss.addon.mixin;

import meteordevelopment.meteorclient.systems.modules.Module;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Lets the translation system swap a module's display strings.
 * Only title/description are touched; name stays as the config/command key.
 */
@Mixin(value = Module.class, remap = false)
public interface ModuleTitleAccessor {
    @Mutable
    @Accessor("title")
    void wwss$setTitle(String title);

    @Mutable
    @Accessor("description")
    void wwss$setDescription(String description);
}
