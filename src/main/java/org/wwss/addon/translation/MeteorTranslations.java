package org.wwss.addon.translation;

import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.ResourceReloaderKeys;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleResourceReloader;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.resource.ResourceReloader;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import org.wwss.addon.mixin.ModuleTitleAccessor;
import org.wwss.addon.mixin.SettingTitleAccessor;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Resource-pack driven translation for Meteor module/setting display strings.
 *
 * <p>Translations live in the vanilla language system under
 * {@code assets/wwss-addon/lang/<language>.json}, so a resource pack can
 * override or extend them exactly like vanilla translations, and they follow
 * the game language. Keys:
 * <ul>
 *   <li>{@code meteor.module.<module-name>.title}</li>
 *   <li>{@code meteor.module.<module-name>.description}</li>
 *   <li>{@code meteor.setting.<module-name>.<setting-name>.title}</li>
 *   <li>{@code meteor.setting.<module-name>.<setting-name>.description}</li>
 *   <li>{@code meteor.setting-group.<module-name>.<group-name>.title}</li>
 *   <li>{@code meteor.setting-group.<group-name>.title} (generic fallback for
 *       group names shared by many modules, e.g. {@code General})</li>
 * </ul>
 *
 * <p>On every client resource reload (startup, language switch, resource pack
 * change) originals are restored first, then any key present in the current
 * language is applied. Entries without a translation keep the original
 * English. Module/setting {@code name} fields are never touched because they
 * are the NBT config and command keys. SettingGroup has no title field and
 * its {@code name} is the NBT config key too, so group titles are kept in a
 * side map and swapped in only when the settings GUI draws the section
 * header (see SettingGroupTitleMixin).
 *
 * <p>Note: settings with the same name in different groups of one module
 * share a translation key.
 *
 * <p><b>Temporarily disabled</b> ({@link #ENABLED} is {@code false}): some
 * modules still render incorrectly with translated text, so nothing is
 * applied and the GUI shows stock Meteor text. All resources are kept
 * ({@code zh_tw.json}, this class and the translation mixins). To restore:
 * set {@link #ENABLED} to {@code true} and re-add {@code ModuleTitleAccessor},
 * {@code SettingTitleAccessor}, {@code SettingGroupTitleMixin},
 * {@code WMultiLabelMixin} and {@code WTooltipMixin} to
 * {@code wwss-addon.mixins.json}.
 */
public final class MeteorTranslations extends SimpleResourceReloader<Void> {
    /** Master switch for the whole translation feature; see class doc. */
    public static final boolean ENABLED = false;

    private static final Identifier ID = Identifier.of("wwss-addon", "meteor_translations");

    /** Original {title, description} per module/setting, captured before first apply. */
    private static final Map<Object, String[]> ORIGINALS = new IdentityHashMap<>();

    /** Display title per setting group for the current language; name itself is never mutated. */
    private static final Map<SettingGroup, String> GROUP_TITLES = new IdentityHashMap<>();

    /** Translated group title for the settings GUI, or the original name when untranslated. */
    public static String groupTitle(SettingGroup group) {
        if (!ENABLED) return group.name;
        return GROUP_TITLES.getOrDefault(group, group.name);
    }

    private MeteorTranslations() {
    }

    public static void register() {
        if (!ENABLED) return;
        ResourceLoader loader = ResourceLoader.get(ResourceType.CLIENT_RESOURCES);
        loader.registerReloader(ID, new MeteorTranslations());
        // Run after vanilla languages are loaded so I18n reflects the new language/packs.
        loader.addReloaderOrdering(ResourceReloaderKeys.Client.LANGUAGES, ID);
    }

    @Override
    protected Void prepare(ResourceReloader.Store store) {
        return null;
    }

    @Override
    protected void apply(Void prepared, ResourceReloader.Store store) {
        for (Module module : Modules.get().getAll()) {
            String[] original = ORIGINALS.computeIfAbsent(module,
                m -> new String[]{module.title, module.description});
            ModuleTitleAccessor accessor = (ModuleTitleAccessor) module;
            accessor.wwss$setTitle(translate("meteor.module." + module.name + ".title", original[0]));
            accessor.wwss$setDescription(translate("meteor.module." + module.name + ".description", original[1]));

            for (SettingGroup group : module.settings) {
                // Module-specific key first, then the generic group-name key
                // (covers built-in groups like General), then the original name.
                GROUP_TITLES.put(group, translate(
                    "meteor.setting-group." + module.name + "." + group.name + ".title",
                    translate("meteor.setting-group." + group.name + ".title", group.name)));

                for (Setting<?> setting : group) {
                    String[] settingOriginal = ORIGINALS.computeIfAbsent(setting,
                        s -> new String[]{setting.title, setting.description});
                    SettingTitleAccessor settingAccessor = (SettingTitleAccessor) setting;
                    String base = "meteor.setting." + module.name + "." + setting.name;
                    settingAccessor.wwss$setTitle(translate(base + ".title", settingOriginal[0]));
                    settingAccessor.wwss$setDescription(translate(base + ".description", settingOriginal[1]));
                }
            }
        }
    }

    private static String translate(String key, String original) {
        return I18n.hasTranslation(key) ? I18n.translate(key) : original;
    }
}
