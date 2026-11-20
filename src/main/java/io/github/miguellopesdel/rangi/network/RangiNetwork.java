package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public final class RangiNetwork {
    private static final String VERSION = "49";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            Rangi.id("main"), () -> VERSION, VERSION::equals, VERSION::equals);

    private RangiNetwork() {
    }

    private static boolean managementRegistered;
    public static synchronized void registerManagement() {
        if (managementRegistered) return;
        CHANNEL.messageBuilder(LimboActionPacket.class, 8, NetworkDirection.PLAY_TO_SERVER)
                .encoder(LimboActionPacket::encode).decoder(LimboActionPacket::decode).consumerMainThread(guard(LimboActionPacket::handle)).add();
        CHANNEL.messageBuilder(LimboStatePacket.class, 9, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LimboStatePacket::encode).decoder(LimboStatePacket::decode).consumerMainThread(guard(LimboStatePacket::handle)).add();
        managementRegistered = true;
    }

    private static <M> java.util.function.BiConsumer<M, java.util.function.Supplier<net.minecraftforge.network.NetworkEvent.Context>> guard(
            java.util.function.BiConsumer<M, java.util.function.Supplier<net.minecraftforge.network.NetworkEvent.Context>> handler) {
        return (message, context) -> {
            var sender = context.get().getSender();
            if (sender == null || io.github.miguellopesdel.rangi.authority.BodyDivision.canAct(sender) || letsGo(message)) handler.accept(message, context);
        };
    }

    /**
     * Whether a packet only lets go of or stops something (a key let go of, a recording or an action given up): let
     * through even while the body cannot act (divided), so nothing is left held or firing because the letting go was lost.
     */
    private static boolean letsGo(Object message) {
        return message instanceof AbilityPacket a && a.action() == AbilityPacket.Action.RELEASE_USE
                || message instanceof PetrifyFirePacket f && !f.firing()
                || message instanceof VoiceCommandPacket v && v.action() == VoiceCommandPacket.CANCEL
                || message instanceof LimboActionPacket l && l.action() == LimboActionPacket.Action.CANCEL;
    }

    public static void register() {
        registerManagement();
        CHANNEL.messageBuilder(VoiceCommandPacket.class, 59, NetworkDirection.PLAY_TO_SERVER)
                .encoder(VoiceCommandPacket::encode).decoder(VoiceCommandPacket::decode)
                .consumerMainThread(guard(VoiceCommandPacket::handle)).add();
        CHANNEL.messageBuilder(VoiceResultPacket.class, 60, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(VoiceResultPacket::encode).decoder(VoiceResultPacket::decode)
                .consumerMainThread(guard(VoiceResultPacket::handle)).add();
        CHANNEL.messageBuilder(ArmsPacket.class, 48, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ArmsPacket::encode).decoder(ArmsPacket::decode).consumerMainThread(guard(ArmsPacket::handle)).add();
        CHANNEL.messageBuilder(AbilityPacket.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(AbilityPacket::encode)
                .decoder(AbilityPacket::decode)
                .consumerMainThread(guard(AbilityPacket::handle))
                .add();
        CHANNEL.messageBuilder(BeamPacket.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BeamPacket::encode)
                .decoder(BeamPacket::decode)
                .consumerMainThread(guard(BeamPacket::handle))
                .add();
        CHANNEL.messageBuilder(ErasePacket.class, 2, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ErasePacket::encode)
                .decoder(ErasePacket::decode)
                .consumerMainThread(guard(ErasePacket::handle))
                .add();
        CHANNEL.messageBuilder(ScanPacket.class, 3, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ScanPacket::encode)
                .decoder(ScanPacket::decode)
                .consumerMainThread(guard(ScanPacket::handle))
                .add();
        CHANNEL.messageBuilder(HeartSyncPacket.class, 4, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(HeartSyncPacket::encode)
                .decoder(HeartSyncPacket::decode)
                .consumerMainThread(guard(HeartSyncPacket::handle))
                .add();
        CHANNEL.messageBuilder(AbilityStatePacket.class, 5, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(AbilityStatePacket::encode)
                .decoder(AbilityStatePacket::decode)
                .consumerMainThread(guard(AbilityStatePacket::handle))
                .add();
        CHANNEL.messageBuilder(SelectAbilityPacket.class, 6, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SelectAbilityPacket::encode)
                .decoder(SelectAbilityPacket::decode)
                .consumerMainThread(guard(SelectAbilityPacket::handle))
                .add();
        CHANNEL.messageBuilder(HeartLinkFxPacket.class, 7, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(HeartLinkFxPacket::encode)
                .decoder(HeartLinkFxPacket::decode)
                .consumerMainThread(guard(HeartLinkFxPacket::handle))
                .add();
        CHANNEL.messageBuilder(FlightStatePacket.class, 10, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(FlightStatePacket::encode)
                .decoder(FlightStatePacket::decode)
                .consumerMainThread(guard(FlightStatePacket::handle))
                .add();
        CHANNEL.messageBuilder(TransitPacket.class, 11, NetworkDirection.PLAY_TO_SERVER)
                .encoder(TransitPacket::encode)
                .decoder(TransitPacket::decode)
                .consumerMainThread(guard(TransitPacket::handle))
                .add();
        CHANNEL.messageBuilder(PetrifyFirePacket.class, 12, NetworkDirection.PLAY_TO_SERVER)
                .encoder(PetrifyFirePacket::encode)
                .decoder(PetrifyFirePacket::decode)
                .consumerMainThread(guard(PetrifyFirePacket::handle))
                .add();
        CHANNEL.messageBuilder(PetrifyBeamPacket.class, 13, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PetrifyBeamPacket::encode)
                .decoder(PetrifyBeamPacket::decode)
                .consumerMainThread(guard(PetrifyBeamPacket::handle))
                .add();
        CHANNEL.messageBuilder(PetrifySyncPacket.class, 14, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PetrifySyncPacket::encode)
                .decoder(PetrifySyncPacket::decode)
                .consumerMainThread(guard(PetrifySyncPacket::handle))
                .add();
        CHANNEL.messageBuilder(PocketEntriesPacket.class, 15, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PocketEntriesPacket::encode)
                .decoder(PocketEntriesPacket::decode)
                .consumerMainThread(guard(PocketEntriesPacket::handle))
                .add();
        CHANNEL.messageBuilder(PocketActionPacket.class, 16, NetworkDirection.PLAY_TO_SERVER)
                .encoder(PocketActionPacket::encode)
                .decoder(PocketActionPacket::decode)
                .consumerMainThread(guard(PocketActionPacket::handle))
                .add();
        CHANNEL.messageBuilder(PocketRiftPacket.class, 17, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PocketRiftPacket::encode)
                .decoder(PocketRiftPacket::decode)
                .consumerMainThread(guard(PocketRiftPacket::handle))
                .add();
        CHANNEL.messageBuilder(LawSyncPacket.class, 18, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LawSyncPacket::encode)
                .decoder(LawSyncPacket::decode)
                .consumerMainThread(guard(LawSyncPacket::handle))
                .add();
        CHANNEL.messageBuilder(PrisonSyncPacket.class, 19, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PrisonSyncPacket::encode)
                .decoder(PrisonSyncPacket::decode)
                .consumerMainThread(guard(PrisonSyncPacket::handle))
                .add();
        CHANNEL.messageBuilder(SentencePacket.class, 20, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SentencePacket::encode)
                .decoder(SentencePacket::decode)
                .consumerMainThread(guard(SentencePacket::handle))
                .add();
        CHANNEL.messageBuilder(ExclusionPacket.class, 21, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ExclusionPacket::encode)
                .decoder(ExclusionPacket::decode)
                .consumerMainThread(guard(ExclusionPacket::handle))
                .add();
        CHANNEL.messageBuilder(PassageSyncPacket.class, 22, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PassageSyncPacket::encode)
                .decoder(PassageSyncPacket::decode)
                .consumerMainThread(guard(PassageSyncPacket::handle))
                .add();
        CHANNEL.messageBuilder(BlackHolePacket.class, 23, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BlackHolePacket::encode)
                .decoder(BlackHolePacket::decode)
                .consumerMainThread(guard(BlackHolePacket::handle))
                .add();
        CHANNEL.messageBuilder(DivisionPacket.class, 26, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DivisionPacket::encode)
                .decoder(DivisionPacket::decode)
                .consumerMainThread(guard(DivisionPacket::handle))
                .add();
        CHANNEL.messageBuilder(ApproachPacket.class, 27, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ApproachPacket::encode)
                .decoder(ApproachPacket::decode)
                .consumerMainThread(guard(ApproachPacket::handle))
                .add();
        CHANNEL.messageBuilder(LaunchStrikePacket.class, 28, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LaunchStrikePacket::encode)
                .decoder(LaunchStrikePacket::decode)
                .consumerMainThread(guard(LaunchStrikePacket::handle))
                .add();
        CHANNEL.messageBuilder(BlackHeartMobPacket.class, 29, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BlackHeartMobPacket::encode)
                .decoder(BlackHeartMobPacket::decode)
                .consumerMainThread(guard(BlackHeartMobPacket::handle))
                .add();
        CHANNEL.messageBuilder(SelectVariantPacket.class, 30, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SelectVariantPacket::encode)
                .decoder(SelectVariantPacket::decode)
                .consumerMainThread(guard(SelectVariantPacket::handle))
                .add();
        CHANNEL.messageBuilder(LaunchAirPacket.class, 31, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LaunchAirPacket::encode)
                .decoder(LaunchAirPacket::decode)
                .consumerMainThread(guard(LaunchAirPacket::handle))
                .add();
        CHANNEL.messageBuilder(LimboRiftPacket.class, 32, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LimboRiftPacket::encode)
                .decoder(LimboRiftPacket::decode)
                .consumerMainThread(guard(LimboRiftPacket::handle))
                .add();
        CHANNEL.messageBuilder(LimboPortalListPacket.class, 33, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LimboPortalListPacket::encode)
                .decoder(LimboPortalListPacket::decode)
                .consumerMainThread(guard(LimboPortalListPacket::handle))
                .add();
        CHANNEL.messageBuilder(LimboPortalPacket.class, 34, NetworkDirection.PLAY_TO_SERVER)
                .encoder(LimboPortalPacket::encode)
                .decoder(LimboPortalPacket::decode)
                .consumerMainThread(guard(LimboPortalPacket::handle))
                .add();
        CHANNEL.messageBuilder(EyeSightPacket.class, 35, NetworkDirection.PLAY_TO_SERVER)
                .encoder(EyeSightPacket::encode)
                .decoder(EyeSightPacket::decode)
                .consumerMainThread(guard(EyeSightPacket::handle))
                .add();
        CHANNEL.messageBuilder(AncestralStatePacket.class, 36, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(AncestralStatePacket::encode).decoder(AncestralStatePacket::decode).consumerMainThread(guard(AncestralStatePacket::handle)).add();
        CHANNEL.messageBuilder(AncestralActionPacket.class, 37, NetworkDirection.PLAY_TO_SERVER)
                .encoder(AncestralActionPacket::encode).decoder(AncestralActionPacket::decode).consumerMainThread(guard(AncestralActionPacket::handle)).add();
        CHANNEL.messageBuilder(AncestralAbsorbPacket.class, 38, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(AncestralAbsorbPacket::encode).decoder(AncestralAbsorbPacket::decode).consumerMainThread(guard(AncestralAbsorbPacket::handle)).add();
        CHANNEL.messageBuilder(AncestralRootPacket.class, 39, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(AncestralRootPacket::encode).decoder(AncestralRootPacket::decode).consumerMainThread(guard(AncestralRootPacket::handle)).add();
        CHANNEL.messageBuilder(RevelationCatalogPacket.class, 40, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RevelationCatalogPacket::encode).decoder(RevelationCatalogPacket::decode).consumerMainThread(guard(RevelationCatalogPacket::handle)).add();
        CHANNEL.messageBuilder(RevelationQueryPacket.class, 41, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RevelationQueryPacket::encode).decoder(RevelationQueryPacket::decode).consumerMainThread(guard(RevelationQueryPacket::handle)).add();
        CHANNEL.messageBuilder(RevelationInfoPacket.class, 42, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RevelationInfoPacket::encode).decoder(RevelationInfoPacket::decode).consumerMainThread(guard(RevelationInfoPacket::handle)).add();
        CHANNEL.messageBuilder(RevelationGuidePacket.class, 43, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RevelationGuidePacket::encode).decoder(RevelationGuidePacket::decode).consumerMainThread(guard(RevelationGuidePacket::handle)).add();
        CHANNEL.messageBuilder(RevelationRevealPacket.class, 44, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RevelationRevealPacket::encode).decoder(RevelationRevealPacket::decode).consumerMainThread(guard(RevelationRevealPacket::handle)).add();
        CHANNEL.messageBuilder(ExileListPacket.class, 45, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ExileListPacket::encode).decoder(ExileListPacket::decode).consumerMainThread(guard(ExileListPacket::handle)).add();
        CHANNEL.messageBuilder(ExileActionPacket.class, 46, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ExileActionPacket::encode).decoder(ExileActionPacket::decode).consumerMainThread(guard(ExileActionPacket::handle)).add();
        CHANNEL.messageBuilder(FirmamentPacket.class, 47, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(FirmamentPacket::encode).decoder(FirmamentPacket::decode).consumerMainThread(guard(FirmamentPacket::handle)).add();
        CHANNEL.messageBuilder(LegionPacket.class, 49, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LegionPacket::encode).decoder(LegionPacket::decode).consumerMainThread(guard(LegionPacket::handle)).add();
        CHANNEL.messageBuilder(ProspectChoicePacket.class, 52, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ProspectChoicePacket::encode).decoder(ProspectChoicePacket::decode).consumerMainThread(guard(ProspectChoicePacket::handle)).add();
        CHANNEL.messageBuilder(ArmLootPacket.class, 51, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ArmLootPacket::encode).decoder(ArmLootPacket::decode).consumerMainThread(guard(ArmLootPacket::handle)).add();
        CHANNEL.messageBuilder(UprootPiecePacket.class, 53, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(UprootPiecePacket::encode).decoder(UprootPiecePacket::decode).consumerMainThread(guard(UprootPiecePacket::handle)).add();
        CHANNEL.messageBuilder(UprootReachPacket.class, 55, NetworkDirection.PLAY_TO_SERVER)
                .encoder(UprootReachPacket::encode).decoder(UprootReachPacket::decode).consumerMainThread(guard(UprootReachPacket::handle)).add();
        CHANNEL.messageBuilder(UprootMovePacket.class, 54, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(UprootMovePacket::encode).decoder(UprootMovePacket::decode).consumerMainThread(guard(UprootMovePacket::handle)).add();
        CHANNEL.messageBuilder(UprootMountainPacket.class, 56, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(UprootMountainPacket::encode).decoder(UprootMountainPacket::decode).consumerMainThread(guard(UprootMountainPacket::handle)).add();
        CHANNEL.messageBuilder(UprootImpactPacket.class, 57, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(UprootImpactPacket::encode).decoder(UprootImpactPacket::decode).consumerMainThread(guard(UprootImpactPacket::handle)).add();
        CHANNEL.messageBuilder(ArmsHiddenPacket.class, 58, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ArmsHiddenPacket::encode).decoder(ArmsHiddenPacket::decode).consumerMainThread(guard(ArmsHiddenPacket::handle)).add();
        CHANNEL.messageBuilder(EjectaPacket.class, 65, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(EjectaPacket::encode).decoder(EjectaPacket::decode).consumerMainThread(guard(EjectaPacket::handle)).add();
        CHANNEL.messageBuilder(ClimatePacket.class, 66, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ClimatePacket::encode).decoder(ClimatePacket::decode).consumerMainThread(guard(ClimatePacket::handle)).add();
        CHANNEL.messageBuilder(ImpactPacket.class, 64, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ImpactPacket::encode).decoder(ImpactPacket::decode).consumerMainThread(guard(ImpactPacket::handle)).add();
        CHANNEL.messageBuilder(UprootBoxPacket.class, 63, NetworkDirection.PLAY_TO_SERVER)
                .encoder(UprootBoxPacket::encode).decoder(UprootBoxPacket::decode).consumerMainThread(guard(UprootBoxPacket::handle)).add();
        CHANNEL.messageBuilder(PosturePacket.class, 62, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PosturePacket::encode).decoder(PosturePacket::decode).consumerMainThread(guard(PosturePacket::handle)).add();
        CHANNEL.messageBuilder(UprootLoosePacket.class, 61, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(UprootLoosePacket::encode).decoder(UprootLoosePacket::decode).consumerMainThread(guard(UprootLoosePacket::handle)).add();
        CHANNEL.messageBuilder(LegionClusterPacket.class, 50, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LegionClusterPacket::encode).decoder(LegionClusterPacket::decode).consumerMainThread(guard(LegionClusterPacket::handle)).add();
        CHANNEL.messageBuilder(MistressScornPacket.class, 69, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MistressScornPacket::encode).decoder(MistressScornPacket::decode).consumerMainThread(guard(MistressScornPacket::handle)).add();
        CHANNEL.messageBuilder(MistressStrikePacket.class, 68, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MistressStrikePacket::encode).decoder(MistressStrikePacket::decode).consumerMainThread(guard(MistressStrikePacket::handle)).add();
        CHANNEL.messageBuilder(EclipseStrikePacket.class, 67, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(EclipseStrikePacket::encode).decoder(EclipseStrikePacket::decode).consumerMainThread(guard(EclipseStrikePacket::handle)).add();
        CHANNEL.messageBuilder(PathPacket.class, 24)
                .encoder(PathPacket::encode)
                .decoder(PathPacket::decode)
                .consumerMainThread(guard(PathPacket::handle))
                .add();
    }
}
