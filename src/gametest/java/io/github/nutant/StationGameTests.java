package io.github.nutant;

import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.function.Consumer;

record StationGameTests(String suite, int timeout, Case... tests) {

    record Case(String name, Consumer<GameTestHelper> body) {

        Identifier id() {
            return Identifier.fromNamespaceAndPath(StationMod.ID, name);
        }
    }

    void registerFunctions(RegisterEvent event) {
        for (var test : tests) event.register(Registries.TEST_FUNCTION, test.id(), test::body);
    }

    void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(Identifier.fromNamespaceAndPath(StationMod.ID, suite));
        var data = new TestData<>(environment, Identifier.fromNamespaceAndPath(StationMod.ID, "empty"), timeout, 0, true);
        for (var test : tests) {
            var key = ResourceKey.create(Registries.TEST_FUNCTION, test.id());
            event.registerTest(test.id(), new FunctionGameTestInstance(key, data));
        }
    }

    static void restore(GameTestHelper helper, StationEntity station, CompoundTag tag) {
        station.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), tag));
    }
}
