package org.wwss.addon;

import com.mojang.logging.LogUtils;
import meteordevelopment.meteorclient.addons.GithubRepo;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.hud.HudGroup;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.slf4j.Logger;
import org.wwss.addon.modules.w_Burrow;
import org.wwss.addon.modules.w_BurrowTest;
import org.wwss.addon.modules.w_CevBreaker;
import org.wwss.addon.modules.w_NoCrash;
import org.wwss.addon.modules.w_MaceKill;
import org.wwss.addon.modules.w_PacketMinePlus;
import org.wwss.addon.modules.w_Scaffold;
import org.wwss.addon.modules.w_ScaffoldTest;
import org.wwss.addon.modules.w_SpearKill;
import org.wwss.addon.modules.betterelytrafly.w_BetterElytraFly;
import org.wwss.addon.translation.MeteorTranslations;

public class wwssAddon extends MeteorAddon {
    public static final Logger LOG = LogUtils.getLogger();
    public static final Category CATEGORY = new Category("wwss-addon");
    public static final HudGroup HUD_GROUP = new HudGroup("wwss-addon");

    @Override
    public void onInitialize() {
        LOG.info("Initializing Meteor Addon Template");

        // Modules
        Modules.get().add(new w_NoCrash());
        Modules.get().add(new w_BetterElytraFly(wwssAddon.CATEGORY));
        Modules.get().add(new w_Burrow());
        Modules.get().add(new w_BurrowTest());
        Modules.get().add(new w_PacketMinePlus());
        Modules.get().add(new w_CevBreaker());
        Modules.get().add(new w_SpearKill());
        Modules.get().add(new w_MaceKill());
        Modules.get().add(new w_Scaffold());
        Modules.get().add(new w_ScaffoldTest());

        // Resource-pack driven Meteor translation (applied on resource reload)
        MeteorTranslations.register();
//
//        // Commands
//        Commands.add(new CommandExample());
//
//        // HUD
//        Hud.get().register(HudExample.INFO);
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(CATEGORY);
    }

    @Override
    public String getPackage() {
        return "org.wwss.addon";
    }

    @Override
    public GithubRepo getRepo() {
        return new GithubRepo("wwssaaddwwss", "meteor-addon");
    }
}
