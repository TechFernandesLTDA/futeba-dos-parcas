# Multi-Source Venue Enrichment Report (R10)

- Generated at: `2026-12-06T04:15:59.406491+00:00`
- Total locations audited: **243**
- Locations with non-destructive enrichment patches: **243**
- Missing `fields` subdocs planned for creation: **130**

## Coverage Before vs After (Missing Counts across 243 Locations)

| Field / Gap | Missing Before | Missing After | Delta Filled |
|---|---:|---:|---:|
| `amenities` | 219 | 189 | +30 |
| `cep` | 83 | 77 | +6 |
| `description` | 39 | 39 | +0 |
| `instagram` | 210 | 195 | +15 |
| `latitude` | 168 | 14 | +154 |
| `longitude` | 168 | 14 | +154 |
| `opening_hours_by_day` | 243 | 161 | +82 |
| `phone` | 84 | 78 | +6 |
| `photo_url` | 229 | 229 | +0 |
| `profile_completeness_score` | 243 | 0 | +243 |
| `rain_policy` | 243 | 230 | +13 |
| `time_zone` | 3 | 0 | +3 |
| `website` | 178 | 174 | +4 |
| `whatsapp` | 222 | 201 | +21 |
| `zero_fields` | 130 | 0 | +130 |

## Source Contributions

- `osm_nominatim`: **236** field fills
- `venue_schedule_normalized`: **82** field fills
- `brasilapi_cep_v2`: **80** field fills
- `official_website`: **67** field fills
- `viacep`: **32** field fills
- `maps_r9`: **29** field fills
- `osm_local`: **8** field fills
- `curated_dataset`: **8** field fills
- `derived_field_coverage`: **3** field fills
- `uf_timezone_map`: **3** field fills

## Flagged Non-Overwritten Source Conflicts (14)

- `00CCpmF80wickQD6CzNU` (Soratto Futebol Society): `phone` kept=`(47) 3425-5925` vs candidate=`(47) 99641-5758` (`maps_r9`)
- `4pBXd4KGSJDochvOiPvq` (Armazém da Bola): `phone` kept=`(41) 3308-2044` vs candidate=`(41) 98897-6608` (`maps_r9`)
- `C0HE03DawHhiFvwYHkl9` (Arena Mauá): `phone` kept=`(41) 99780-6656` vs candidate=`(41) 99561-1931` (`maps_r9`)
- `ELbAu0wkD9aDnD7N7dkx` (Brasil Soccer): `phone` kept=`(41) 98403-9747` vs candidate=`+55-41-98403-9747` (`official_website`)
- `GMeyxwTbOE1QerhBCgUw` (Ricardinho Sports): `phone` kept=`(41) 3503-7156` vs candidate=`(41) 98754-8314` (`maps_r9`)
- `Gj0X3NCYJhS4C2ho95Ie` (Locação de Quadras (Quadra do Marcelo)): `phone` kept=`(41) 3642-3744` vs candidate=`(41) 99714-1471` (`maps_r9`)
- `MVJv01Ero6d6FdvHNXSr` (América Sports And Fitness): `phone` kept=`(41) 3366-9294` vs candidate=`(41) 99261-8582` (`maps_r9`)
- `PkAjfD4QOyCukHK9pM7N` (Arena Soccer): `phone` kept=`(51) 3307-6400` vs candidate=`(51) 98974-1288` (`maps_r9`)
- `RgBYspsl4eD6I4QNC6lc` (Estação da Bola Futebol Indoor): `phone` kept=`(48) 3334-3535` vs candidate=`(48) 98413-3535` (`maps_r9`)
- `TUy2XDIRz8sCUaSXd7ye` (Contorno da Bola): `phone` kept=`(41) 3373-7001` vs candidate=`(41) 98849-0857` (`maps_r9`)
- `TUy2XDIRz8sCUaSXd7ye` (Contorno da Bola): `phone` kept=`(41) 3373-7001` vs candidate=`+55 41 98849-0857` (`official_website`)
- `X8wJ57o6eLF30lZdNXql` (Atlanta Locação de Quadras de Esportes): `phone` kept=`(41) 3275-1711` vs candidate=`(41) 99824-0201` (`maps_r9`)
- `ZlQIx9Dmiayg7UseGZZq` (Quadra Sete Esportes - Locação de Quadra): `phone` kept=`(41) 3276-1099` vs candidate=`(41) 99897-7187` (`maps_r9`)
- `zMy9DLGBQpLF0PTILwRl` (Arena Amigos da Bola): `phone` kept=`(41) 99272-6241` vs candidate=`(41) 3206-6241` (`curated_dataset`)
