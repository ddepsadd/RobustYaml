# Changelog
All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](http://keepachangelog.com/en/1.0.0/)
and this project adheres to [Semantic Versioning](http://semver.org/spec/v2.0.0.html).

## 1.1.0
- Built for Rider 2026.3 (against 2026.3.2, checked to link on 2026.3.0 too); 2026.2 is no longer supported.
- The plugin declares the Rider line it is built for (`until-build="263.*"`): a newer Rider disables it as incompatible instead of loading it broken, the way 1.0.1 hung Solution Explorer in 2026.3.
- Solution Explorer no longer loads forever on Rider 2026.3.2: the "Robust Prototypes" root built its folders through a constructor that 2026.3.2 changed (`NoSuchMethodError`), and the failure stalled the whole tree.
- Keys of a dictionary that name prototypes are references: Ctrl+click, Find Usages, rename and completion work on `materials:`, `reactants:`, `cost:`, `satiations:` and the other dictionaries keyed by `ProtoId` directly under a prototype, a component or a `!type:` item, and on `weights:` of a `weightedRandom`, whose kind is read off the keys already written (game presets in `secret_weights.yml`, objective groups, lawsets…).
- Completion of such keys puts first the ids the same field already holds elsewhere, with the count beside them: the presets other `weights:` tables weigh come before `Sandbox` and `Deathmatch`, the usual materials of a recipe before the rest.
- An unknown id among the keys of such a `weights:` is a warning with a quick fix, and the keys of typed dictionaries are checked at all — they never were.
- Renaming a prototype rewrites the keys of dictionaries that name it, and only those of its own kind.
- A value under a key whose name means different things in different classes is a reference when its owner says it holds ids: `rules:` of a game preset, `tags:` of `Tag`, `proto:` of an ammo provider and 120 such names in all, about 47 000 values of ss14-wega. Ctrl+click, Find Usages and rename now reach them; renaming a game rule entity used to leave every preset naming it behind.
- Find Usages and rename started from a declaration or a dictionary key keep to its kind: the game preset `Zombie` no longer collects the entity `Zombie` (`EntProtoId … = "Zombie"`, `parent:` and the rest), and a value whose kind cannot be told while the id belongs to several kinds is listed as a rename conflict instead of being rewritten.
- A string field the code uses as the key of a sprite layer — `layer:` of `ClothingLayerBookmark` — completes the layer names the content declares in `map:`.
- The hover over a prototype's own `id:` and `parent:` shows its card even when the id is declared by several kinds (`Zombie` is an entity, a game preset, an antag and three more); it used to stay empty.
- A localization key written as the key of a flow mapping (`swappable-instrument-style-aah: {52: 0}`) is no longer reported unused.
- `enum.Type.Member` references: completion of enum names and members, and an error with a quick fix on an unknown enum or member.
- The colour picker opens without an alpha channel for six-digit colours, so its hex field no longer reads `…FF`.
- Completion on the first column of a prototype file offers `- type: ` instead of a bare `type:`.
- A key repeated in one mapping is an error: the engine refuses the whole file on it.
- `!type:` completion works in sequence items (`- !t` under `effects:`) and retries while the backend is still looking up the types.
- `satiations:` of `Satiation` is read as the dictionary it wraps: satiation types as keys, their fields below.
- Nested keys under generic types keep their type argument: `types:` is completed under the thresholds of `SatiationDamage`.
- An id in an `EntProtoId<T>` field is checked to carry the component `T`, inherited ones included, as the linter demands.
- Every path-typed field is a path: `mapPath:`, `useSound:`, `configPath:` and the rest get navigation, completion and the missing-file check.
- Keys of sprite and sound specifiers and construction steps are completed: `sprite`/`state` under `sprites:` and `icon:`, `path`/`collection`/`params` under `soundHit:` and every sound, `material`/`tool`/`tag`/… in a construction step.
- Enter after `- !type:X` goes to the keys of that item; a dash typed there moves back to the list. Keys already written under a dictionary are not offered again, and a chosen one is closed with its colon. Tags are no longer offered on an empty line.
- Prototype variants (`id: !type:CreateVariants`) are understood: every id of `values:` is declared, navigable and renamable, `parent:` and `graph:` naming them resolve, and the tag is no longer an unknown type. Values listed under the tag count as values of their field: a variant `parent:` keeps the chain, and Find Usages and rename see them.
- Ctrl+click on an id declared by several kinds goes to the declaration of the kind the field expects, not the first one found.
- Renaming an id no longer reformats the lines it touches, and Ctrl+Z undoes it in every file.
- Structure View works: the plugin now declares the YAML backend module it needs.

## 1.0.1
- Sprite states can be renamed: the frame, `meta.json` and every `state:` that uses it move together.
- Hovers no longer hang behind modal dialogs such as the merge conflict resolver.
- Live templates no longer fail on a missing YAML base context.

## 1.0.0
- First release of the plugin. Is everything new (&gt;w,&lt;)?
