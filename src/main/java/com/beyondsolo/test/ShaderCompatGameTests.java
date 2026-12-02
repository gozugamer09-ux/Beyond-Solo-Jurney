package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The mod has to look right under a shader pack (Iris with Complementary Reimagined is in the pack). Shader mods read
 * a texture named {@code X_s.png} or {@code X_n.png} next to an {@code X.png} as X's specular or normal map and leave
 * it out of the texture atlas, so such a texture shows as the purple and black missing texture under a pack: the S-rank
 * hunter license did. No texture of the mod may be named like that. (How the skill effects stay visible under a pack is
 * client side, {@code client.render.LateFx}.)
 */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ShaderCompatGameTests {
    private static final String ARENA = "evaluation_zone";

    @GameTest(template = ARENA)
    public static void noTextureIsTakenForAShaderMap(GameTestHelper helper) {
        Path textures = ModList.get().getModFileById(BeyondSolo.MOD_ID).getFile().findResource("assets", BeyondSolo.MOD_ID, "textures");
        helper.assertTrue(Files.isDirectory(textures), "the mod's textures folder could not be read: " + textures);
        List<String> clashes = new ArrayList<>();
        int seen = 0;
        try (Stream<Path> files = Files.walk(textures)) {
            Set<String> all = new HashSet<>();
            List<Path> pngs = files.filter(p -> p.getFileName() != null && p.getFileName().toString().endsWith(".png")).toList();
            for (Path p : pngs) all.add(textures.relativize(p).toString().replace('\\', '/'));
            for (String name : all) {
                seen++;
                String base = name.substring(0, name.length() - ".png".length());
                if ((base.endsWith("_s") || base.endsWith("_n")) && all.contains(base.substring(0, base.length() - 2) + ".png"))
                    clashes.add(name);
            }
        } catch (Exception e) {
            helper.fail("the mod's textures could not be listed: " + e);
            return;
        }
        helper.assertTrue(seen > 100, "only " + seen + " textures were found under " + textures);
        helper.assertTrue(clashes.isEmpty(), "shader packs would leave out these textures (rename them): " + clashes);
        helper.assertTrue(Files.exists(textures.resolve("item/hunter_license_rank_s.png")), "the S-rank hunter license texture is missing");
        helper.succeed();
    }

    private ShaderCompatGameTests() {}
}
