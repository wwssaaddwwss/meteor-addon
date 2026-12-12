package org.wwss.addon;

import com.mojang.logging.LogUtils;
import meteordevelopment.meteorclient.addons.GithubRepo;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.hud.HudGroup;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.slf4j.Logger;
import org.wwss.addon.modules.Burrow;
import org.wwss.addon.modules.CevBreaker;
import org.wwss.addon.modules.NoCrash;
import org.wwss.addon.modules.PacketMinePlus;
import org.wwss.addon.modules.betterelytrafly.BetterElytraFly;

public class wwssAddon extends MeteorAddon {
    public static final Logger LOG = LogUtils.getLogger();
    public static final Category CATEGORY = new Category("wwss-addon");
    public static final HudGroup HUD_GROUP = new HudGroup("wwss-addon");

    @Override
    public void onInitialize() {
        LOG.info("Initializing Meteor Addon Template");

        // Modules
        Modules.get().add(new NoCrash());
        Modules.get().add(new BetterElytraFly(wwssAddon.CATEGORY));
        Modules.get().add(new Burrow());
        Modules.get().add(new PacketMinePlus());
        Modules.get().add(new CevBreaker());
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
