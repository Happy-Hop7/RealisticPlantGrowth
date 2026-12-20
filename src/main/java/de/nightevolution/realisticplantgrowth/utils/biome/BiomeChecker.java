package de.nightevolution.realisticplantgrowth.utils.biome;

import de.nightevolution.realisticplantgrowth.ConfigManager;
import de.nightevolution.realisticplantgrowth.RealisticPlantGrowth;
import de.nightevolution.realisticplantgrowth.utils.Logger;
import de.nightevolution.realisticplantgrowth.utils.mapper.MaterialMapper;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.route.Route;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Biome;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Utility class for checking if a given plant {@link Material} and {@link Biome} combination is valid
 * based on configured BiomeGroups and Default Biomes.
 */
public class BiomeChecker {
    private final RealisticPlantGrowth instance;
    private final ConfigManager cm;
    private final Logger logger;

    private final Material plantMaterial;
    private final String currentBiomeNameSpace;

    private static final Route biomeGroupsListRoute = Route.from("BiomeGroup", "Groups");
    private static final Route defaultBiomeListRoute = Route.from("Default", "Biome");
    private final Route currentPlantRoute;

    private String matchingBiomeGroup;
    private Section plantSection;

    private final static Map<Material, Biome> validBiomesCache = new HashMap<>();



    /**
     * Constructs a {@link BiomeChecker} for a specific plant {@link Material} and {@link org.bukkit.NamespacedKey}.
     *
     * @param plantMaterial The {@link Material} of the plant.
     * @param currentBiomeNameSpace  The current {@link org.bukkit.NamespacedKey} of a {@link Biome} where the plant is located.
     */
    public BiomeChecker(@NotNull Material plantMaterial, @NotNull NamespacedKey currentBiomeNameSpace) {
        instance = RealisticPlantGrowth.getInstance();
        this.cm = instance.getConfigManager();
        MaterialMapper materialMapper = instance.getVersionMapper().getMaterialMapper();

        this.plantMaterial = plantMaterial;
        this.currentBiomeNameSpace = currentBiomeNameSpace.asString();

        this.currentPlantRoute = materialMapper.getConfigKeyByMaterial(plantMaterial);

        logger = new Logger(this.getClass().getSimpleName(), RealisticPlantGrowth.isVerbose(), RealisticPlantGrowth.isDebug());
        logger.verbose("Creating new Biome Checker.");
        logger.verbose("NameSpacedKey: " + currentBiomeNameSpace.asString()); // e.g. terralith:moonlight_valley
        initPlantSection();
    }


    /**
     * Initializes the plant {@link Section} from the {@link ConfigManager}.
     * Throws an exception if the section cannot be obtained.
     */
    private void initPlantSection() {
        logger.verbose(currentPlantRoute.toString());
        Optional<Section> optionalSection = cm.getGrowthModifierSection(currentPlantRoute);
        if (optionalSection.isEmpty()) {
            logger.error("Couldn't read GrowthModifier section for '" + plantMaterial + "'!");
            throw new IllegalArgumentException("Check your GrowthModifiers.yml!");
        }
        plantSection = optionalSection.get();
    }


    /**
     * Checks if the configured BiomeGroups include the current {@link Biome}.
     *
     * @return true if the current {@link Biome} is in any BiomeGroup, false otherwise.
     */
    private boolean checkBiomeGroups() {
        List<String> biomeGroupStringList = getBiomeGroupStringList();
        if (!biomeGroupStringList.isEmpty()) {
            for (String biomeGroup : biomeGroupStringList) {
                for (String biomeString : cm.getBiomeSetOfBiomeGroup(biomeGroup)) {
                    logger.verbose("returned String: " + biomeString);
                    logger.verbose("String to check: " + currentBiomeNameSpace);
                    if (biomeString.equalsIgnoreCase(currentBiomeNameSpace)) {
                        matchingBiomeGroup = biomeGroup;
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Checks if the current {@link Biome} is listed explicitly in the Default {@link Biome} list.
     * The keyword {@code ALL} is not considered here, see {@link #isDefaultForAllBiomes()}.
     *
     * @return true if the current {@link Biome} is in the list of Default {@link Biome}s, false otherwise.
     */
    private boolean isListedInDefaultBiomes() {
        Optional<List<String>> optionalStringList = plantSection.getOptionalStringList(defaultBiomeListRoute);
        List<String> biomeStringList = optionalStringList.orElseGet(ArrayList::new);
        if (!biomeStringList.isEmpty() && !isAllKeyword(biomeStringList)) {

            // Handles given namespaced biome key in the default Biome section
            if (biomeStringList.contains(currentBiomeNameSpace)) {
                return true;
            }

            // Check if Bukkit Biome name match
            for (String biomeString : biomeStringList) {
                NamespacedKey vanillaBiomeKey = getVanillaBiomeKey(biomeString);
                if (vanillaBiomeKey == null) {
                    logger.verbose("Not a vanilla Biome: " + biomeString);
                } else if (vanillaBiomeKey.asString().equalsIgnoreCase(currentBiomeNameSpace)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Checks if the Default {@link Biome} list consists only of the keyword {@code ALL}.
     *
     * @return true if the Default section applies to all {@link Biome}s, false otherwise.
     */
    private boolean isDefaultForAllBiomes() {
        return isAllKeyword(plantSection.getOptionalStringList(defaultBiomeListRoute).orElseGet(ArrayList::new));
    }

    private static boolean isAllKeyword(@NotNull List<String> biomeStringList) {
        return biomeStringList.size() == 1 && biomeStringList.getFirst().equalsIgnoreCase("ALL");
    }

    /**
     * Converts a Bukkit biome name from the configuration (e.g. {@code PLAINS}) into the {@link NamespacedKey}
     * of the corresponding vanilla {@link Biome} (e.g. {@code minecraft:plains}).
     *
     * @param biomeName The Bukkit biome name to convert.
     * @return The {@link NamespacedKey} of the {@link Biome}, or {@code null} if no such {@link Biome} is registered.
     */
    @Nullable
    public static NamespacedKey getVanillaBiomeKey(@NotNull String biomeName) {
        NamespacedKey key = NamespacedKey.fromString(biomeName.toLowerCase(Locale.ROOT));
        if (key == null) {
            return null;
        }

        Biome biome = RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME).get(key);
        return biome != null ? key : null;
    }

    public static void clearCache() {
        validBiomesCache.clear();
    }

    /**
     * Checks if the plant can grow in the current {@link Biome}, from the most specific to the most general rule:
     * <ol>
     *     <li>{@link Biome} listed explicitly in the Default section -> Default modifiers</li>
     *     <li>First matching BiomeGroup, in the order of the plant's {@code Groups} list -> BiomeGroup modifiers</li>
     *     <li>Default {@link Biome} list is {@code ALL} -> Default modifiers</li>
     * </ol>
     *
     * @return true if the current {@link Biome} is valid for the plant, false otherwise.
     */
    public boolean isValid() {
        // TODO: implement caching
        // 1. Biomes listed explicitly in the Default section take precedence over BiomeGroups
        if (isListedInDefaultBiomes()) {
            return true;
        }
        // 2. First matching BiomeGroup, in the order of the plant's 'Groups' list
        if (checkBiomeGroups()) {
            return true;
        }
        // 3. 'ALL' makes every remaining biome valid with the Default modifiers
        return isDefaultForAllBiomes();
    }

    @NotNull
    public List<String> getBiomeGroupStringList() {
        Optional<List<String>> biomeGroupStringList = plantSection.getOptionalStringList(biomeGroupsListRoute);
        return biomeGroupStringList.orElseGet(ArrayList::new);
    }

    @NotNull
    public List<String> getDefaultBiomes() {
        Optional<List<String>> biomeStringList = plantSection.getOptionalStringList(defaultBiomeListRoute);
        List<String> stringList = biomeStringList.orElseGet(ArrayList::new);

        if (isAllKeyword(stringList)) {
            return List.of("ALL");
        }

        return stringList;
    }

    @Nullable
    public String getMatchingBiomeGroup() {
        return matchingBiomeGroup;
    }


}
