package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.workshop.SoundCaptions;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.Captions;
import org.bson.BsonDocument;
import org.joml.Vector3d;

record CaptionTests(SelfTest test, World world, PretendPlayer visitor) {
    private void option(String mode) {
        CommandManager.get().handleCommand(visitor.ref(), "kinetic captions " + mode);
    }

    private Captions preference() { return WorkshopPreferences.captions(visitor.ref().getReference()); }

    private boolean showing() {
        var ref = visitor.ref().getReference();
        return ref.getStore().getComponent(ref, Player.getComponentType()).getHudManager()
            .getCustomHud("Infinite_Kinetic_Captions") != null;
    }

    private void play(String name, int east, int above) {
        int sound = SoundEvent.getAssetMap().getIndex("SFX_Kinetic_" + name);
        var ref = visitor.ref().getReference();
        var at = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
        SoundUtil.playSoundEvent3dToPlayer(ref, sound, SoundCategory.SFX,
            at.x + east, at.y + above, at.z, ref.getStore());
    }

    private void local(String name) {
        SoundUtil.playSoundEvent2dToPlayer(visitor.ref(), SoundEvent.getAssetMap().getIndex("SFX_Kinetic_" + name), SoundCategory.SFX);
    }

    void run(Runnable then) {
        var listener = visitor.ref().getReference();
        var start = new Vector3d(listener.getStore().getComponent(listener, TransformComponent.getComponentType()).getPosition());
        test.listeningRoom(visitor);
        var keys = SoundEvent.getAssetMap().getAssetMap().keySet().stream()
            .filter(k -> k.startsWith("SFX_Kinetic_")).sorted().toList();
        var missing = keys.stream().filter(k -> SoundCaptions.describe(k, I18nModule.DEFAULT_LANGUAGE) == null).toList();
        test.expect(keys.size() >= 144 && missing.isEmpty() && SoundCaptions.describe("SFX_Other", "en-US") == null,
            "all " + keys.size() + " workshop sounds have captions · missing " + missing);
        test.expect("Low whistle C3".equals(SoundCaptions.describe("SFX_Kinetic_Whistle_Low_1", "en-US"))
                && "High whistle C6".equals(SoundCaptions.describe("SFX_Kinetic_Whistle_High_13", "en-US")),
            "captions use the whistle's register and pitch");
        var rules = KineticSettings.CODEC.decode(BsonDocument.parse("{'CaptionRows':9,'CaptionSeconds':-1}"), new ExtraInfo());
        test.expect(rules.captionRows() == 4 && rules.captionSeconds() == 1, "bound caption count and lifetime");
        var codec = WorkshopPreferences.CODEC;
        var book = codec.decode(BsonDocument.parse("{'Captions':'Alerts'}"), new ExtraInfo());
        test.expect(codec.decode(codec.encode(book.clone(), new ExtraInfo()), new ExtraInfo()).captions() == Captions.ALERTS,
            "a saved character keeps the selected captions");
        test.expect(preference() == Captions.OFF && !showing(), "no extra overlay until the player requests captions");
        int wait = Math.max(12, world.getTps() / 2);
        var text = visitor.captions;
        option("on");
        test.later(wait, () -> {
            test.expect(preference() == Captions.ON, "enable captions without operator permission");
            for (int band = 1; band <= 4; band++) play("Motor_" + band, 0, 4);
            play("Whistle_High_13", 6, 0);
            local("Rail_Brake");
        });
        test.later(2 * wait, () -> {
            test.expect(showing() && "Train brakes".equals(text.get("Sound0")) && "".equals(text.get("Range0"))
                    && "High whistle C6".equals(text.get("Sound1")) && "E 6".equals(text.get("Range1")),
                "local sounds omit directions while a whistle gives a bearing and distance · " + text);
            test.expect("Motor hums".equals(text.get("Sound2")) && "Up 4".equals(text.get("Range2"))
                    && !text.containsKey("Sound3"), "collapse all four speed bands to a single caption · " + text);
            option("alerts");
        });
        test.later(3 * wait, () -> {
            test.expect(preference() == Captions.ALERTS, "switch from all sounds to alerts");
            local("Clock_Tick");
            play("Elevator_Arrive", -3, 0);
            local("Page_Turn");
        });
        test.later(4 * wait, () -> {
            test.expect(showing() && "Lift arrives".equals(text.get("Sound0")) && "W 3".equals(text.get("Range0"))
                && !text.containsValue("Clock ticks") && !text.containsValue("Page turns") && !text.containsValue("High whistle C6"),
                "alerts clear the old stream and suppress incidental sounds · " + text);
            option("something");
        });
        int after = 4 * wait + world.getTps() * KineticSettings.current().captionSeconds();
        test.later(after, () -> {
            test.expect(!showing() && preference() == Captions.ALERTS,
                "quiet periods clear the panel and an unknown option leaves the setting intact · " + text);
            local("Chime");
        });
        test.later(after + wait, () -> {
            test.expect(showing() && text.containsValue("Bell rings"), "a fresh chime reopens captions after expiry");
            option("off");
        });
        test.later(after + 2 * wait, () -> {
            local("Rail_Whistle");
            test.expect(!showing() && preference() == Captions.OFF, "turning captions off clears the HUD immediately");
        });
        test.later(after + 3 * wait, () -> {
            test.expect(!showing(), "sounds sent after opting out stay off screen");
            visitor.stand(start.x, start.y, start.z);
            then.run();
        });
    }
}
