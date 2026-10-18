# ViaBedrock Data Asset Sources

This file lists all the sources/code to obtain the data assets used in ViaBedrock.  
If a file is not listed here, it has been created manually and is updated manually.

The Java data generator and its setup steps are in [generator/README.md](generator/README.md).

### data/bedrock/biome_definitions.json

[CloudburstMC/Data](https://github.com/CloudburstMC/Data/blob/a8a4341d7763d6eb8547cff3ca46b4153d60163d/stripped_biome_definitions.json)

### data/bedrock/biomes.json

[axolotl-pm/BedrockData](https://github.com/axolotl-pm/BedrockData/blob/aeb5f24894f1873dde6f7b4f39490ad85ce59094/biome_id_map.json)

### data/bedrock/block_id_meta_to_1_12_0_nbt.bin

[PMMP/BedrockBlockUpgradeSchema](https://github.com/pmmp/BedrockBlockUpgradeSchema/blob/8b72c47109e174ac7f17c3ac546748f8e49a5fdf/id_meta_to_nbt/1.12.0.bin)

### data/bedrock/block_legacy_id_map.json

[PMMP/BedrockBlockUpgradeSchema](https://github.com/pmmp/BedrockBlockUpgradeSchema/blob/79bb3ad542ef19e828fdf1fa6adc54f1fa4b3bb5/block_legacy_id_map.json)

### data/bedrock/block_palette.nbt

[GeyserMC/Geyser](https://github.com/GeyserMC/Geyser/blob/fd35d5918ae8e8b6c05d91179315fa00413c1f65/core/src/main/resources/bedrock/block_palette.26_60.nbt)

### data/bedrock/data_driven_blocks.nbt

Upstream uses [the same data bytes](https://github.com/CloudburstMC/Data/blob/e5c84599b43b2670e9c22ae3d032f925a7d9590c/data_driven_blocks.nbt).
Unmodified [CloudburstMC/Data snapshot](https://github.com/CloudburstMC/Data/blob/0021592b1a4253528bad1e1d8b537e306e097557/data_driven_blocks.nbt).
Its SHA-256 is `6177d78243a36ec6e28d4b0d22df1fa3c191e0cd61082ab8c85df0b15a1e1d9d`.
The bundled [Cloudburst data license](src/main/resources/META-INF/licenses/cloudburst-data.txt) covers this file.

The file contains a gzip-compressed, big-endian NBT compound keyed by block identifier.
Its 98 keys match the server-defined vanilla registrations captured from BDS 1.26.60.6, protocol 2225.
Official Bedrock 1.26.60.5 registries confirm that these types require definitions in `StartGame`.
The loader uses their names to filter the canonical palette. It preserves canonical state objects, hashes, and ordering.

To restore this verified snapshot, run:

```bash
curl --fail --location https://raw.githubusercontent.com/CloudburstMC/Data/0021592b1a4253528bad1e1d8b537e306e097557/data_driven_blocks.nbt --output src/main/resources/assets/viabedrock/data/bedrock/data_driven_blocks.nbt
sha256sum src/main/resources/assets/viabedrock/data/bedrock/data_driven_blocks.nbt
```

For a protocol update, select a matching source revision and compare its registrations with stock BDS and the native client.
Then update the source link, checksum, and palette regression expectations together.
The complete block palette alone does not identify conditional registrations.

### data/bedrock/block_item_states.json

This file records defaults, auxiliary variants, and legacy serialization names for Bedrock 1.26.51.1, protocol 2193.
A pinned BDS Script API 2.9.0 fixture obtains defaults for all 1,477 registered blocks.
The query removes virtual legacy accessor fields before comparing registered state properties.
Exactly 26 defaults differ from canonical palette slot zero.

A separate inventory fixture compares 4,950 numeric-data cases across 75 command-available block item types.
It corrects the previous all-zero glow-lichen table, including the legacy face-bit remapping.
The remaining curated auxiliary entries and serialization names retain the target reference data.
These server checks do not independently verify the Windows client's cold auxiliary cache or custom archetype constructors.

### data/bedrock/block_property_values.json

The property values come from the original property serializers in Bedrock 1.26.51.1, build 51061372, protocol 2193.
The private executable reference runs the complete property initializer and serializes all 708 observed ordinals across 118 property names.
`direction` has a declared count of four, but chalkboards register sixteen values.
The bundled block palette supplies each block's legacy ID, property set, domain count, and canonical order.
These inputs reconstruct sparse descriptor metadata without a second per-block ID or offset table.

### data/bedrock/block_sounds.json

This file has been generated using `./gradlew generateBedrockSoundLists` from the official bedrock client's assets folder.

### data/bedrock/block_traits.json

[microsoft.com](https://learn.microsoft.com/en-us/minecraft/creator/documents/intro-block-traits?view=minecraft-bedrock-stable)  
[Mojang/bedrock-samples](https://github.com/Mojang/bedrock-samples/blob/84aa19df535fcf6d044f28bf76f236029bd8407a/metadata/doc_modules/addons.json)  
[wiki.bedrock.dev](https://wiki.bedrock.dev/blocks/block-traits.html)

### data/bedrock/effects.json

[minecraft.wiki](https://minecraft.wiki/w/Effect)

### data/bedrock/entity_identifiers.nbt

[Kaooot/bedrock-network-data](https://github.com/Kaooot/bedrock-network-data/blob/6abdab1f549ffafdd627f4d4de34709a0e981345/release/1.26.40/entity_identifiers.nbt)

### data/bedrock/game_rules.json

This file has been dumped from a BDS server using [CloudburstMC/ProxyPass](https://github.com/CloudburstMC/ProxyPass).

### data/bedrock/item_tags.json

[Kaooot/bedrock-network-data](https://github.com/Kaooot/bedrock-network-data/blob/6abdab1f549ffafdd627f4d4de34709a0e981345/release/1.26.40/item_tags.json)

### data/bedrock/level_sound_event_mappings.json

This file has been generated using `./gradlew generateBedrockSoundLists` from the official bedrock client's assets folder.

### data/bedrock/particles.json

This file has been generated using `./gradlew generateBedrockParticleList` from the official bedrock client's assets folder.

### data/bedrock/runtime_item_states.json

[CloudburstMC/Data](https://github.com/CloudburstMC/Data/blob/293c848098cc636a2758937fb6610b8bed1f12c5/runtime_item_states.json)

### data/bedrock/sounds.json

This file has been generated using `./gradlew generateBedrockSoundLists` from the official bedrock client's assets folder.

### data/custom/block_tags.json and data/custom/potted_blockstates.json

Run `./gradlew syncDerivedMappings` after updating the Bedrock palette and Java registry. It adds sign and shelf tags and directly named potted blocks. Other entries in these files remain curated.

### data/java/block_light_properties.json

This file has been created manually using the light emission and light-filtering block tables from [minecraft.wiki](https://minecraft.wiki/w/Light). State dependent light emission is implemented in
`BedrockMappingData#loadBlockLightProperties`.

### data/java/effects.json

This file can be dumped with the Fabric mod in `generator`.

### data/java/entity_data_fields.json

This file can be dumped with the Fabric mod in `generator`.

### data/java/heightmap_blockstates.nbt

This file can be dumped with the Fabric mod in `generator`.

### data/java/registries.nbt

This file can be dumped from a vanilla server with the Fabric mod in `generator`.

### data/java/tags.nbt

This file can be dumped from a vanilla server with the Fabric mod in `generator`.

### data/java/via_mappings.json

[ViaVersion/Mappings](https://github.com/ViaVersion/Mappings/blob/e999640a3742e87080972cf13b15e329d5fada32/mappings/mapping-26.3.json)

### block_state_upgrade_schema/*

[opencollab-incubator/BedrockBlockUpgradeSchema](https://github.com/opencollab-incubator/BedrockBlockUpgradeSchema/tree/master/nbt_upgrade_schema)

### item_upgrade_schema/*

[opencollab-incubator/BedrockItemUpgradeSchema](https://github.com/opencollab-incubator/BedrockItemUpgradeSchema/tree/master)

### resource_packs/*

These files have been generated using `./gradlew generateBedrockPacks` from the official bedrock client's assets folder.

### skin_packs/*

These files have been generated using `./gradlew generateBedrockPacks` from the official bedrock client's assets folder.

### Bedrock 1.26.60 source snapshot

The protocol update uses [Mojang protocol 2225 metadata](https://github.com/Mojang/bedrock-protocol-docs/releases/tag/v1.26.60).
Client resources come from the [1.26.60.5 GDK archive](https://github.com/bubbles-wow/mcbe-gdk-unpack-archive/releases/tag/1.26.60.5).
The archive SHA-256 is `a36945ad3b28d762d31d4533168a102294b55e8f88fe2c570485493fb3d15f08`.
The resource generators use its non-empty original files and unpacked archives.
Particle identifiers include compiled definitions with formats 1.26.10, 1.26.30, and 1.26.50.

The palette keeps state version 1.21.60.33 while adding connection properties to redstone, fire, and chorus plants.
The connection upgrade adds missing properties and preserves explicit values at that unchanged version.
New experimental blocks, entities, particles, and sounds use Java shape or type fallbacks where direct equivalents are absent.
These fallbacks do not establish complete behavior or visual parity for the experimental features.

The entity registry retains the stable 26.60.6 BDS table captured through an offline NetherNet bootstrap.
It adds `minecraft:ice_ball` with numeric ID 156 to the previous stable table.
The generated experimental sound table also requires `minecraft:frostbite`.
Its identifier, spawn egg, and numeric ID 155 come from the matching client definition and `ActorType` metadata.
The Frostbite entry is a curated experimental addition, not part of the default server registry capture.

### data/bedrock/block_registry_aliases.json

Curated native block aliases for Bedrock 1.26.51.1, build 51061372, protocol 2193.
The matching executable and private registry lookup probes supply these identities.
Keep primary registrations ahead of alias lookup.
Namespace fallback and complete runtime registration still need native comparison.


### data/bedrock/item_factories.json

Curated constructor defaults and cooking traits for Bedrock 1.26.51.1, build 51061372, protocol 2193.
The matching native executable has SHA-256 `537c0aee2e79afbdc94b44b28e00f466ae62bc50e2733d953b430db9dbaa9ee7`.
Private constructor and typed component-loader probes supply the values.
The table retains factory identity separately from advertised runtime IDs.
Component descriptions record actual native key dispatch separately from the factory version.
The pre-packet catalog has one component-name getter: the warped-fungus-on-a-stick definition.
Its constructor supplies the complete default key. Explicit data-driven reconstruction selects the ordinary component reader instead.
Ordered native controls verify construction before updates and fallback construction after updates.
Ordinary names retain 559 constructor-owned keys across fourteen methods that ignore descriptors and userdata.
The initialized native registry confirms these keys after element-table initialization and completes all 2,630 cleanup callbacks.
Descriptor names retain constructor descriptions and variants for 41 definitions across thirteen additional native methods.
The providers read exact descriptor metadata and typed userdata for buckets, dyes, books, maps, beds, banners, shields, and education items.
A composed private corpus contains 10,906 original native outputs from two initialized registry contexts.
The map context runs its complete structure-identity CRT initializer before key production.
Its 266 results replace the same input tuples in the base corpus; 66 keys change after initialization.
Both native contexts complete their original cleanup assertions. Another 9,089 bounded controls retain typed field and constructor behavior.
Block-backed item providers retain 1,343 actual constructor associations across five native methods.
They distinguish associated defaults, auxiliary-resolved blocks, empty names, wool/carpet flags, and the sapling registry fallback.
The 131 subtype transforms all retain their identity auxiliary virtual.
Potion, arrow and compound keys still require separate providers.
It covers stacking state and cooking categories; it does not define icons, use actions or equipment behavior.

### data/bedrock/block_name_keys.json

Compiled block-definition primary keys from Bedrock 1.26.51.1, build 51061372, protocol 2193.
The native control executes all 1,379 actual registered definitions after the real element-list initializer.
It completes all 2,629 static cleanup callbacks without tracked allocations or locks.
These are definition-owned keys, separate from item factory identity, runtime IDs, auxiliary state resolution, and localization.
Asset-defined blocks and custom display-name components remain outside this table.
