package io.papermc.paper.command.brigadier.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.EntitySelectorArgumentResolver;

import java.util.List;

/**
 * Adds the argument types of the smoke commands that MockBukkit does not implement. It skips a test that asks for one.
 * Paper finds this class as a service, which is why it is in Paper's package. Only the self test on a server parses with
 * the real types.
 */
public final class SmokeArgumentProviderMock extends VanillaArgumentProviderMock {

    @Override
    public ArgumentType<BlockPositionResolver> blockPosition() {
        return reader -> {
            reader.readInt();
            reader.skip();
            reader.readInt();
            reader.skip();
            reader.readInt();
            return source -> null;
        };
    }

    @Override
    public ArgumentType<EntitySelectorArgumentResolver> entities() {
        return reader -> {
            reader.readUnquotedString();
            return source -> List.of();
        };
    }
}
