package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.AbilityPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import io.github.miguellopesdel.rangi.registry.ModParticles;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

public final class RangiClient {
    private RangiClient() {
    }

    @Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModBus {
        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(ModEntities.COSMIC_EYE.get(), CosmicEyeRenderer::new);
            event.registerEntityRenderer(ModEntities.LAUNCHED_OBJECT.get(), LaunchedObjectRenderer::new);
            event.registerEntityRenderer(ModEntities.END_BEAST.get(), EndBeastRenderer::new);
            event.registerEntityRenderer(ModEntities.PEARL_MANTA.get(), WorldHeartCreatureRenderer::new);
            event.registerEntityRenderer(ModEntities.AURELIA_LUCIS.get(), WorldHeartCreatureRenderer::new);
            event.registerEntityRenderer(ModEntities.ARMS_MISTRESS.get(), ArmsMistressRenderer::new);
            event.registerEntityRenderer(ModEntities.METREAS.get(), MetreasRenderer::new);
            // the carrying hands are drawn with the other arms of shadow, not as a model
            event.registerEntityRenderer(ModEntities.BORNE_HANDS.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
            event.registerBlockEntityRenderer(io.github.miguellopesdel.rangi.registry.ModShrine.BLACK_HEART_ENTITY.get(), BlackHeartRenderer::new);
        }

        @SubscribeEvent
        public static void setup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
            ClientFlight.install();
            ClientPetrify.install();
            ClientLaws.install();
            ClientPath.install();
            event.enqueueWork(() -> net.minecraft.client.gui.screens.MenuScreens.register(
                    io.github.miguellopesdel.rangi.registry.ModMenus.POCKET.get(), PocketScreen::new));
        }

        @SubscribeEvent
        public static void registerReloadListeners(net.minecraftforge.client.event.RegisterClientReloadListenersEvent event) {
            // models read from the resources are read again when they reload (an edited model shows without a restart)
            event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) resources -> {
                ArmsMistressRenderer.reload();
                MetreasRenderer.reload();
            });
        }

        @SubscribeEvent
        public static void registerShaders(net.minecraftforge.client.event.RegisterShadersEvent event) throws java.io.IOException {
            PetrifyRenderTypes.registerShaders(event);
            ArmRenderTypes.registerShaders(event);
            ShadowMesh.registerShaders(event);
        }

        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            event.register(RangiKeys.ABILITY_WHEEL);
            event.register(RangiKeys.USE_ABILITY);
            event.register(RangiKeys.CYCLE_MODE);
            event.register(RangiKeys.FIRE_COSMIC_EYE);
            event.register(RangiKeys.MANAGE_LIMBO);
            event.register(RangiKeys.POSTURES);
            event.register(RangiKeys.GUIDE);
        }

        /** The shadow's embrace is drawn as part of every player, wide-armed skins and slim ones alike. */
        @SubscribeEvent
        public static void addLayers(EntityRenderersEvent.AddLayers event) {
            for (String skin : event.getSkins()) {
                if (event.getSkin(skin) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer renderer) {
                    renderer.addLayer(new ShadowEmbrace(renderer));
                }
            }
        }

        @SubscribeEvent
        public static void registerSkies(net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent event) {
            event.register(Rangi.id("world_heart"), new WorldHeartSkyEffects());
            event.register(Rangi.id("limbo"), new LimboSkyEffects());
            event.register(Rangi.id("hyperspace"), new HyperspaceSkyEffects());
            event.register(Rangi.id("beyond_world"), new BeyondWorldSkyEffects());
        }

        @SubscribeEvent
        public static void registerParticles(RegisterParticleProvidersEvent event) {
            event.registerSpriteSet(ModParticles.GREEN_FLAME.get(), GreenFlameParticle.Provider::new);
            event.registerSpriteSet(ModParticles.GREEN_EMBER.get(), GreenEmberParticle.Provider::new);
        }

        @SubscribeEvent
        public static void registerOverlays(RegisterGuiOverlaysEvent event) {
            event.registerBelowAll("rangi_world_heart_glitch",
                    (gui, graphics, partialTick, width, height) -> WorldHeartSkyEffects.renderGlitch(graphics, width, height, partialTick));
            event.registerAboveAll("rangi_hud", (gui, graphics, partialTick, width, height) -> {
                AbilityHud.render(graphics, width, height);
            });
            event.registerAboveAll("rangi_firmament_flash",
                    (gui, graphics, partialTick, width, height) -> ClientFirmament.renderFlash(graphics, width, height, partialTick));
            event.registerAboveAll("rangi_beyond_labels",
                    (gui, graphics, partialTick, width, height) -> ClientBeyond.renderLabels(graphics, width, height));
            event.registerAboveAll("rangi_revelation_compass",
                    (gui, graphics, partialTick, width, height) -> ClientRevelation.renderHud(graphics, width, height));
            event.registerBelowAll("cosmic_eye_tint",
                    (gui, graphics, partialTick, width, height) -> ClientEyeEffects.renderTint(graphics, width, height));
        }
    }

    @Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class ForgeBus {
        /** Whether the use key was already held last tick (see onClientTick). */
        private static boolean useWasDown;
        /** Ticks B has been held (-1: the variant wheel already opened for this press). */
        private static int modeHeld;
        /** Holding B this long opens the variant wheel; a shorter tap steps to the next variant. */
        private static final int VARIANT_HOLD_TICKS = 5;


        /** R with the prospecting arms chosen (at work or not): the search screen opens, as R opens it for revelation. */
        private static boolean choosesProspect(Minecraft mc) {
            if (mc.player == null || ClientAbilityState.selected() != io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS) return false;
            return Math.floorMod(ClientAbilityState.mode(io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS),
                    io.github.miguellopesdel.rangi.arms.ManifestArms.MODES) == 6;
        }

        /**
         * B: a tap steps to the next variant of the selected ability (as it always did); held, it
         * opens the variant wheel, for abilities with more than two to choose from at a glance.
         */
        private static int postureHeld;

        /**
         * The postures' key: a tap turns the last posture on or off again; held, opens their wheel. Whatever
         * power or technique is chosen: they go on beside anything.
         */
        private static void tickPostureKey(Minecraft mc) {
            boolean clicked = false;
            while (RangiKeys.POSTURES.consumeClick()) clicked = true;
            boolean armed = (ClientAbilityState.grantedMask() & (1 << io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS.ordinal())) != 0;
            if (mc.screen != null || mc.player == null || !armed) {
                // (-1, the wheel opened by this press, is kept until the key is let go: closing a screen marks a key
                // still held as down again, which would reopen the wheel or count as a tap)
                if (postureHeld > 0) postureHeld = 0;
                return;
            }
            if (RangiKeys.POSTURES.isDown()) {
                if (postureHeld >= 0 && ++postureHeld >= VARIANT_HOLD_TICKS) {
                    postureHeld = -1;
                    mc.setScreen(new PostureWheelScreen());
                }
                return;
            }
            if (postureHeld > 0 || (clicked && postureHeld == 0)) PostureWheelScreen.tap();
            postureHeld = 0;
        }

        private static void tickModeKey(Minecraft mc) {
            boolean clicked = false;
            while (RangiKeys.CYCLE_MODE.consumeClick()) {
                clicked = true;
            }
            if (mc.screen != null || !ClientAbilityState.hasPower()) {
                // (as with the postures' key: the press that opened the wheel is spent until B is let go)
                if (modeHeld > 0) modeHeld = 0;
                return;
            }
            var ability = ClientAbilityState.selected();
            // with the legion standing, B (tapped or held) bids it instead of changing the technique
            // (each only in its own technique: in any other, B is the techniques' own wheel, the legion or the
            // hand going on meanwhile, so another technique can be used with them)
            int armsMode = Math.floorMod(ClientAbilityState.mode(io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS),
                    io.github.miguellopesdel.rangi.arms.ManifestArms.MODES);
            boolean arms = ability == io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS;
            boolean legion = arms && ClientLegion.ownActive() && (armsMode == io.github.miguellopesdel.rangi.arms.ManifestArms.LEGION
                    || armsMode == io.github.miguellopesdel.rangi.arms.ManifestArms.REARGUARD || armsMode == io.github.miguellopesdel.rangi.arms.ManifestArms.BEATDOWN);
            // with the hand out (reaching, or holding something), B chooses what it does with it; with the arms on a
            // piece of the world (taking it up, or holding it), what is done with it: whatever technique is chosen
            // (as the server has it too: B never changes the technique while they are busy)
            boolean grasp = arms && !legion && ClientGrasp.ownBusy();
            boolean uproot = arms && !legion && !grasp && ClientUproot.ownBusy();
            boolean wheel = uproot || grasp || legion || io.github.miguellopesdel.rangi.ability.AbilityGroup.of(ability).choices(ClientAbilityState.grantedMask()).size() >= 2;
            boolean down = RangiKeys.CYCLE_MODE.isDown();
            if (!wheel) {
                if (clicked) {
                    RangiNetwork.CHANNEL.sendToServer(new AbilityPacket(AbilityPacket.Action.CYCLE_MODE));
                }
                modeHeld = 0;
                return;
            }
            if (down) {
                // (a piece still being taken up: its wheel once it is held, B still down)
                boolean ready = !uproot || ClientUproot.ownHolding();
                if (modeHeld >= 0 && ++modeHeld >= VARIANT_HOLD_TICKS && ready) {
                    modeHeld = -1;
                    mc.setScreen(uproot ? new UprootWheelScreen() : grasp ? new GraspWheelScreen() : legion ? new LegionWheelScreen() : new VariantWheelScreen(ability));
                }
                return;
            }
            if (modeHeld > 0 || (clicked && modeHeld == 0)) {
                RangiNetwork.CHANNEL.sendToServer(new AbilityPacket(AbilityPacket.Action.CYCLE_MODE));
            }
            modeHeld = 0;
        }

        /** The wheel, holding a piece of the world: nearer or farther (instead of the hotbar). */
        @SubscribeEvent
        public static void onScroll(net.minecraftforge.client.event.InputEvent.MouseScrollingEvent event) {
            if (ClientUproot.scroll(event.getScrollDelta())) event.setCanceled(true);
        }

        @SubscribeEvent
        public static void onRenderTick(TickEvent.RenderTickEvent event) {
            if (event.phase == TickEvent.Phase.START) {
                ClientLegion.beginFrame();
                ClientArmLoot.beginFrame();
            }
        }

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) {
                ClientHearts.clear();
                ClientUproot.clear();
                ClientAbilityState.reset();
            }
            while (RangiKeys.MANAGE_LIMBO.consumeClick()) {
                if (mc.screen == null && mc.level != null && io.github.miguellopesdel.rangi.limbo.Limbo.isLimbo(mc.level))
                    RangiNetwork.CHANNEL.sendToServer(io.github.miguellopesdel.rangi.network.LimboActionPacket.simple(io.github.miguellopesdel.rangi.network.LimboActionPacket.Action.OPEN));
            }
            while (RangiKeys.GUIDE.consumeClick()) {
                if (mc.screen == null && ClientAbilityState.hasPower()) mc.setScreen(new GuideScreen(ClientAbilityState.selected()));
            }
            while (RangiKeys.ABILITY_WHEEL.consumeClick()) {
                if (mc.screen == null && ClientAbilityState.hasPower()) {
                    mc.setScreen(new AbilityWheelScreen());
                }
            }
            // One use per physical press: the OS key repeat of a held V must not re-toggle the eye.
            boolean clicked = false;
            while (RangiKeys.USE_ABILITY.consumeClick()) {
                clicked = true;
            }
            boolean down = RangiKeys.USE_ABILITY.isDown();
            boolean pressed = (clicked || down) && !useWasDown;
            // (tearing up a mountain: V starts marking it with two small hands, and V again takes what is marked)
            if (pressed && !ClientMountainPick.press(mc)) {
                RangiNetwork.CHANNEL.sendToServer(new AbilityPacket(AbilityPacket.Action.USE_ABILITY));
            }
            // let go (a tap shorter than a tick is a press and a release at once)
            if (!down && (useWasDown || pressed)) {
                RangiNetwork.CHANNEL.sendToServer(new AbilityPacket(AbilityPacket.Action.RELEASE_USE));
            }
            useWasDown = down;
            tickModeKey(mc);
            tickPostureKey(mc);
            while (RangiKeys.FIRE_COSMIC_EYE.consumeClick()) {
                // prospecting: what to go after is chosen on the search screen
                if (mc.screen == null && choosesProspect(mc)) {
                    mc.setScreen(RevelationScreen.prospecting());
                    continue;
                }
                // digging: in what shape
                if (mc.screen == null && ClientAbilityState.selected() == io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS
                        && Math.floorMod(ClientAbilityState.mode(io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS),
                        io.github.miguellopesdel.rangi.arms.ManifestArms.MODES) == io.github.miguellopesdel.rangi.arms.ManifestArms.EXCAVATE) {
                    ClientExcavate.cycle(mc);
                    continue;
                }
                // building: in what shape
                if (mc.screen == null && ClientBuild.chosen()) {
                    ClientBuild.cycle(mc);
                    continue;
                }
                // tearing up the world: how much is taken (holding a piece, R turns it instead, on the server)
                if (mc.screen == null && ClientUproot.chosen() && !ClientUproot.ownHolding()) {
                    ClientUproot.cycleScope();
                    continue;
                }
                // Impossible Path turns back to the ground on the walker's own client.
                if (ClientAbilityState.selected() != io.github.miguellopesdel.rangi.ability.RangiAbility.PATH || !ClientPath.resetToGround()) {
                    RangiNetwork.CHANNEL.sendToServer(new AbilityPacket(AbilityPacket.Action.SECONDARY));
                }
            }
            ClientBeams.tick();
            ClientImpact.tick();
            ClientErase.tick();
            ClientHeartAnim.tick();
            ClientAuthorities.tick();
            ClientBlackHoles.tick();
            ClientStrikes.tick();
            ClientLimboRifts.tick();
            ClientRevelation.tick();
            ClientFirmament.tick();
        }

        @SubscribeEvent
        public static void onRenderHand(RenderHandEvent event) {
            ClientHeartAnim.renderFirstPersonHand(event);
        }

        @SubscribeEvent
        public static void onFov(ViewportEvent.ComputeFov event) {
            ClientImpact.onFov(event);
        }

        @SubscribeEvent
        public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
            ClientImpact.onCameraAngles(event);
            ClientFirmament.onCameraAngles(event);
        }

        @SubscribeEvent
        public static void onFogColor(ViewportEvent.ComputeFogColor event) {
            net.minecraft.world.phys.Vec3 c = CosmicSky.tintFog(
                    new net.minecraft.world.phys.Vec3(event.getRed(), event.getGreen(), event.getBlue()), (float) event.getPartialTick());
            event.setRed((float) c.x);
            event.setGreen((float) c.y);
            event.setBlue((float) c.z);
        }

        @SubscribeEvent
        public static void onRenderLevel(RenderLevelStageEvent event) {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
                CosmicSky.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                CosmicEyeRenderer.renderSky(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientFirmament.renderSky(event.getPoseStack(), event.getCamera(), event.getPartialTick());
            }
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
                EraseBuffers.flush();
                PetrifyBuffers.flush();
            }
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                ClientBeams.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientPetrify.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientPocket.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientLaws.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientAuthorities.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientBlackHoles.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientStrikes.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientLimboRifts.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientBlackHearts.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientRevelation.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientFirmament.renderWorld(event.getPoseStack(), event.getCamera(), event.getPartialTick());
            }
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
                ClientArms.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientMistress.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientUproot.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientLegion.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientLift.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientBlackHoles.lens(event.getPoseStack(), event.getProjectionMatrix(), event.getCamera(), event.getPartialTick());
                ClientErase.renderCrosses(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientHearts.renderLabels(event.getPoseStack(), event.getCamera(), event.getPartialTick());
                ClientHeartAnim.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
            }
        }
    }
}
