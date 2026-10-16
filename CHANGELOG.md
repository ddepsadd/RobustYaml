# Changelog
All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](http://keepachangelog.com/en/1.0.0/)
and this project adheres to [Semantic Versioning](http://semver.org/spec/v2.0.0.html).

## 1.0.2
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
