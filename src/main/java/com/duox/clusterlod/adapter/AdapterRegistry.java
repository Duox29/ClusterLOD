package com.duox.clusterlod.adapter;

import java.util.List;

public final class AdapterRegistry {
    public record Adapter(String id, boolean meshCacheSafe, boolean lodSafe, boolean animationLodSafe) {
        public static final Adapter NONE = new Adapter("none", false, false, false);
    }

    private record Rule(String id, List<String> patterns, boolean meshCacheSafe, boolean lodSafe, boolean animationLodSafe) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule("extreme_reactors_rotor", List.of("RotorBearingEntityRenderer"), true, false, false),
            new Rule("mekanism_multiblock", List.of(
                    "MultiblockTileEntityRenderer",
                    "RenderThermoelectricBoiler",
                    "RenderSPS",
                    "RenderThermalEvaporationPlant",
                    "RenderDigitalMiner",
                    "RenderFusionReactor",
                    "RenderIndustrialTurbine",
                    "RenderFissionReactor",
                    "RenderTurbineRotor"
            ), true, false, false),
            new Rule("mekanism_cables", List.of(
                    "RenderUniversalCable",
                    "RenderMechanicalPipe",
                    "RenderPressurizedTube",
                    "RenderThermodynamicConductor",
                    "RenderLogisticalTransporter"
            ), true, false, false),
            new Rule("trophy_manager", List.of("TrophyBlockEntityRenderer"), true, false, false),
            new Rule("draconic_energy_core", List.of("RenderTileEnergyCore", "RenderEnergyCoreStabilizer"), true, false, false),
            new Rule("productive_bees", List.of(
                    "CentrifugeBlockEntityRenderer",
                    "FeederBlockEntityRenderer",
                    "JarBlockEntityRenderer",
                    "BottlerBlockEntityRenderer"
            ), true, false, false),
            new Rule("hostile_neural_data_center", List.of("DataCenterRenderer"), true, false, false),
            new Rule("logistics_networks", List.of("LogisticsNodeRenderer"), true, false, false),
            new Rule("ars_mob_jar", List.of("MobJarRenderer"), true, false, false),
            new Rule("entangled", List.of("EntangledBlockEntityRenderer"), true, false, false),
            new Rule("sophisticated_storage", List.of(
                    "net.p3pp3rf1y.sophisticatedstorage.client.render."
            ), true, false, false),
            new Rule("mekanism_machine", List.of(
                    "RenderBin",
                    "RenderEnergyCube",
                    "RenderFluidTank",
                    "RenderDynamicTank",
                    "RenderPersonalChest",
                    "RenderTeleporter",
                    "RenderSeismicVibrator",
                    "RenderPigmentMixer",
                    "RenderNutritionalLiquifier",
                    "RenderDimensionalStabilizer",
                    "RenderIndustrialAlarm"
            ), true, false, false),
            new Rule("vlib_fakeblock", List.of("FakeBlock"), true, false, false)
    );

    private AdapterRegistry() {
    }

    public static Adapter find(String rendererClass, String simpleName, String blockEntityType) {
        for (Rule rule : RULES) {
            for (String pattern : rule.patterns()) {
                if (matches(pattern, rendererClass, simpleName, blockEntityType)) {
                    return new Adapter(rule.id(), rule.meshCacheSafe(), rule.lodSafe(), rule.animationLodSafe());
                }
            }
        }
        return Adapter.NONE;
    }

    public static int count() {
        return RULES.size();
    }

    private static boolean matches(String pattern, String rendererClass, String simpleName, String blockEntityType) {
        return rendererClass != null && rendererClass.contains(pattern)
                || simpleName != null && simpleName.contains(pattern)
                || blockEntityType != null && blockEntityType.contains(pattern);
    }
}
