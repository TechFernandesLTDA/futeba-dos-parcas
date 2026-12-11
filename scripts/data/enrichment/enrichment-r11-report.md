# Multi-Source Venue Enrichment Report (R11)

- Generated at: `2026-12-11T04:14:18.824231+00:00`
- Total locations audited: **491**
- Locations with non-destructive enrichment patches: **491**
- Missing `fields` subdocs planned for creation: **223**
- Existing `fields` subdocs with surface/coverage repairs: **331**
- Centroid coordinates upgraded to street/venue precision: **71**
- Verified real `photo_url` updates (HTTP 200 image/*): **43**
- Safe semantic duplicate deactivation proposals (`games_count == 0`): **2**

## Coverage Before vs After (Missing Counts across 491 Locations)

| Field / Gap | Missing Before | Missing After | Delta Filled |
|---|---:|---:|---:|
| `active_field_surfaces` | 360 | 4 | +356 |
| `amenities` | 437 | 399 | +38 |
| `cep` | 87 | 24 | +63 |
| `description` | 287 | 0 | +287 |
| `instagram` | 415 | 412 | +3 |
| `latitude` | 30 | 8 | +22 |
| `longitude` | 30 | 8 | +22 |
| `opening_hours_by_day` | 409 | 277 | +132 |
| `phone` | 160 | 156 | +4 |
| `photo_categories` | 491 | 436 | +55 |
| `photo_url` | 479 | 436 | +43 |
| `profile_completeness_score` | 248 | 0 | +248 |
| `rain_policy` | 478 | 447 | +31 |
| `website` | 393 | 393 | +0 |
| `whatsapp` | 433 | 430 | +3 |
| `zero_fields` | 223 | 0 | +223 |

## Source Contributions

- `factual_composer`: **460** field fills
- `awesomeapi_cep`: **186** field fills
- `official_website`: **146** field fills
- `curated_dataset`: **125** field fills
- `uf_timezone_map`: **63** field fills
- `photo_categorization`: **55** field fills
- `osm_nominatim_reverse`: **46** field fills
- `curated_evidence`: **39** field fills
- `viacep_address`: **13** field fills
- `brasilapi_cep_v2`: **13** field fills
- `normalized_legacy_photo`: **2** field fills
- `derived_field_coverage`: **2** field fills
- `osm_local`: **1** field fills

## Safe Deduplication Plan (Semantic Duplicates with `games_count == 0`) (2)

- Deactivate `ljVRyAm9wtdF4Q9Sfk0a` (Sul Sete Football Society) -> keep `06vAjkMtAdEr9pOpVQib` (South Seven Football Society Synthetic Grass) [Porto Alegre/RS] | games=0 | reasons=semantic_name_sim:1.00,same_street_number
- Deactivate `fx83yir4bLBIKTHLbN73` (Arena Gol - Projeto2toke Escolinha de Futebol) -> keep `2MQXfliAbM2yXPVNQSxu` (SOCIETY ARENA GOL PLANALTO) [Natal/RN] | games=0 | reasons=shared_name_token,same_street_number_cep

## Flagged Non-Overwritten Source Conflicts (10)

- `DJsgXVEdvwHSfbzRtF4w` (Arena Olímpico): `phone` kept=`(92) 99206-1541` vs candidate=`(92) 3042-0899` (`official_website`)
- `MVJv01Ero6d6FdvHNXSr` (América Sports And Fitness): `phone` kept=`(41) 3366-9294` vs candidate=`(41) 3366-7784` (`official_website`)
- `O9TJN4sImPCF1ZrgQ32m` (Ginásio de Esportes Apollo): `phone` kept=`(41) 99960-2209` vs candidate=`(41) 3278-2209` (`official_website`)
- `QLU7cU39klCVw4r94k05` (Arena GG): `phone` kept=`(41) 99664-5446` vs candidate=`(41) 3550-0111` (`official_website`)
- `mTDfdczRQOuQzb9C91EN` (Playball Ipiranga): `phone` kept=`(11) 2062-6594` vs candidate=`(11) 3611-5519` (`official_website`)
- `ovHQl79mGIFquj9iMOPO` (SESI Guarulhos (espaco esportivo)): `phone` kept=`(11) 2404-7200` vs candidate=`(11) 2404-7202` (`official_website`)
- `zMy9DLGBQpLF0PTILwRl` (Arena Amigos da Bola): `phone` kept=`(41) 99272-6241` vs candidate=`(41) 3206-6241` (`curated_dataset`)
- `curated:sao-caetano-do-sul-sj-futebol-sao-caetano` (SJ Futebol São Caetano): `phone` kept=`(11) 97486-3833` vs candidate=`(11) 4229-3833` (`official_website`)
- `curated:fortaleza-no-alvo-society` (No Alvo Society): `cep` kept=`60813-670` vs candidate=`60540-256` (`osm_local`)
- `curated:sao-luis-aabb-sao-luis` (AABB São Luís): `phone` kept=`(98) 3235-6924` vs candidate=`(98) 99187-9785` (`official_website`)
