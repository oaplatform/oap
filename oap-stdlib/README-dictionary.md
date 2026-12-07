# Dictionary → Java enum generation algorithm

> The `oap-dictionary-maven` Maven plugin (`oap:generate`) was removed when OAP moved to Gradle.
> The last released version that contains it is **25.16.0**.
> This document specifies the algorithm the plugin implemented, so it can be reproduced by any
> other tool (a Gradle task, a script, an IDE action). The dictionary model and parser
> (`oap.dictionary.*`) are still part of `oap-stdlib`.

## Inputs

| Parameter | Former default | Meaning |
|---|---|---|
| `sourceDirectory` | `src/main/resources/dictionary` | directory scanned for dictionary files |
| `sourceDirectoryExts` | `[]` | extension directories (see step 2) |
| `outputDirectory` | `target/generated-sources/dictionary` | root of the generated Java sources |
| `dictionaryPackage` | `dictionary` | Java package of every generated enum |
| `excludes` | `[]` | wildcard patterns of files to skip |

## Algorithm

### 1. Find the files

Take every `*.json` and `*.conf` file directly in `sourceDirectory`. Drop a file when its path,
with separators converted to `/`, matches any pattern in `excludes`
(`FilenameUtils.wildcardMatchOnSystem`: `*` and `?`, case-insensitive on Windows).

Each remaining file is processed independently.

### 2. Parse the dictionary

`DictionaryParser.parse(path, sourceDirectoryExts, new AutoIdStrategy())` — a **new** `AutoIdStrategy` per file.

1. The file is read as HOCON (JSON is valid HOCON).
2. Extensions: for every directory `ext` in `sourceDirectoryExts`, the file
   `ext/<baseName>/<baseName>.conf` is loaded if it exists (`baseName` = file name without
   extension). The original dictionary is used as the base config and the extension files are
   applied on top, so an extension can append values:

   ```hocon
   # dictionary/test-dictionary-no-eid/test-dictionary-no-eid.conf
   values = ${values}[
     { id = id3, title = title3, enabled = true }
   ]
   ```

3. Every node is turned into a `Dictionary`:
   - reserved keys: `id`, `enabled` (default `true`), `eid`, `values` (children, a list or a map;
     in the map form the key becomes the child's `id`), and `name` on the root only;
   - **every other key is a property** of the node, kept with its parsed HOCON/JSON type
     (integer → `Long`, fractional → `Double`, `Boolean`, `String`, list → `ArrayList`, object → `Map`).
4. External id (`eid`) resolution with `AutoIdStrategy`:
   - number → its `int` value; a one-character string → the character code (`"A"` → `65`);
   - missing → the next value of a per-file counter starting at `1`. Children are parsed
     **before** their parent, so the numbering is post-order:

     ```
     id1 { id11, id12 }, id2, id3   →   id11=1, id12=2, id1=3, id2=4, id3=5
     ```
5. `<extends>` references are resolved, then sibling values are checked for duplicate `eid`
   (a duplicate fails the whole run with `DictionaryError`).

### 3. Read the `$generator` block

`$generator` is an ordinary root property; it controls generation only:

```json
"$generator": {
  "$name": "geo-region",
  "$externalIdAs": "character",
  "$children": [
    { "$level": 1, "$name": "geo-country" },
    { "$level": 2, "$name": "geo-city", "$externalIdAs": "integer" }
  ]
}
```

| Key | Default | Meaning |
|---|---|---|
| `$name` | root `name` | name of the root enum |
| `$externalIdAs` | `integer` | `integer` → `int externalId`, `character` → `char externalId` |
| `$children[].$level` | — | depth of the values to collect (`1` = children of the root values) |
| `$children[].$name` | — | name of the extra enum |
| `$children[].$externalIdAs` | `integer` | **not** inherited from the root `$externalIdAs` |

### 4. Decide which enums to generate

One file produces:

- the **root enum**: the root `values` (level 0), and
- one extra enum per `$children` entry: all values at depth `$level`, flattened into one list in
  tree order, then de-duplicated by the pair `(id, eid)` — the first occurrence wins.
  The same `id` with a different `eid` stays twice.

### 5. Enum name

`$name` (or the dictionary `name`) is split on `-`, each part is capitalized, parts are joined:
`test-dictionary-no-eid` → `TestDictionaryNoEid`, `child1` → `Child1`.
Only `-` is a separator; `_` and `.` are kept as is.

### 6. Properties → fields

For each enum:

1. **Names** — the union of the property keys of the enum's values (`$generator` included if it
   is on these values; on the root it is a root property, not a value property). Iteration order
   is `HashSet` order: stable for a given JDK, but neither alphabetical nor file order. The same
   order is used for constants, fields, accessors and the constructor.
2. **Optional** — a property is optional when **at least one root-level value** lacks it.
   This is computed against the root values even for `$children` enums.
3. **Type** — the runtime class of the property in the **first root-level value** that has it
   (also for `$children` enums; a property that exists only below the root makes generation fail
   with `NoSuchElementException`).
4. **Java type**:

   | Parsed class | Required | Optional |
   |---|---|---|
   | `Long` | `long` | `Optional<Long>` |
   | `Double` | `double` | `Optional<Double>` |
   | `Boolean` | `boolean` | `Optional<Boolean>` |
   | `String` | `String` | `Optional<String>` |
   | `ArrayList` | raw `List` | raw `Optional<List>` |

   Required wrappers become primitives (`ClassUtils.wrapperToPrimitive`); everything else keeps
   its simple class name.

### 7. Constants

One constant per value, in value order:

```
<id>(<externalId>, <enabled>[, <property>...])
```

- `<id>` is copied verbatim — it must be a valid Java identifier (`default`, `class`, `1st`,
  `a-b` produce code that does not compile).
- `<externalId>`: `integer` → the number; `character` → `'c'`, the `eid` cast to `char`.
- property literal:

  | Value | Literal |
  |---|---|
  | `String` | `"text"` — **no escaping** of `"` or `\` |
  | `Long` | `1L` |
  | `List` | `asList(e1, e2, ...)`, elements printed by the same rules |
  | `null` / missing | `null` |
  | anything else | `toString()` (`true`, `1.5`) |

  For an optional property: present → `Optional.of(<literal>)`, missing → `Optional.empty()`.
  A required property that is missing in a `$children` value is printed as `null`; for a
  primitive type that does not compile.

### 8. Body

In this order:

1. `private final int|char externalId; private final boolean enabled;`
2. `private final <Type> <name>;` per property
3. `public final <Type> <name>() { return <name>; }` per property
4. constructor `<Enum>( int|char externalId, boolean enabled, <Type> <name>... )`
5. `public static <Enum> valueOf( int externalId )` — a `switch` with `case <eid>: return <id>;`
   for every value (the numeric eid even for `character` enums: `'A'` → `case 65`).
   `default:` returns `UNKNOWN` when a value with id `UNKNOWN` exists, otherwise throws
   `IllegalArgumentException( "Unknown id " + externalId )`.
6. `oap.dictionary.Dictionary` methods — constants answer for themselves only, so the tree
   navigation methods are stubs:

   | Method | Returns |
   |---|---|
   | `getId()` | `name()` |
   | `isEnabled()` | `enabled` |
   | `getExternalId()` | `externalId` (a `char` widens to `int`) |
   | `cloneDictionary()` | `this` |
   | `getOrDefault(String, int)`, `getOrDefault(int, String)` | the default |
   | `get(String)`, `getValue(String)`, `getValue(int)` | `null` |
   | `getValueOpt(String)`, `getProperty(String)` | `Optional.empty()` |
   | `containsValueWithId(String)`, `containsProperty(String)` | `false` |
   | `ids()`, `getValues()` | empty list |
   | `externalIds()` | `new int[0]` |
   | `getProperties()` | empty map |

7. `public int|char externalId()`.

The header is fixed: `package <dictionaryPackage>;`, imports of `oap.dictionary.Dictionary`,
`java.util.Map`, `java.util.Optional`, `java.util.List` and static imports of
`Collections.emptyList`, `Collections.emptyMap`, `Arrays.asList`. Indentation is two spaces.

### 9. Write

Target: `<outputDirectory>/<dictionaryPackage with . → />/<Enum>.java`.
The file is written only when it does not exist or its content differs, so unchanged
dictionaries do not trigger recompilation.

## Example

Input `dictionary/test-dictionary-externalIdAsCharacter.json`:

```json
{
  "name": "test-dictionary-externalIdAsCharacter",
  "$generator": {
    "$externalIdAs": "character",
    "$children": [
      { "$level": 1, "$name": "child1" },
      { "$level": 2, "$name": "child2" }
    ]
  },
  "values": [
    {
      "id": "id1", "title": "title1", "enabled": true, "eid": "A",
      "p1": 1, "p2": "1", "p3": true, "p4": [ true, false ], "p5": [ "test1", "test2" ],
      "values": [
        { "id": "sid11", "eid": 10, "values": [
          { "id": "sid111", "title": "t1", "eid": 101 },
          { "id": "sid112", "eid": 102 },
          { "id": "default", "eid": 1000 }
        ] },
        { "id": "sid12", "eid": 11, "values": [
          { "id": "sid121", "eid": 111 },
          { "id": "default", "eid": 1000 }
        ] }
      ]
    },
    { "id": "id2", "title": "title2", "enabled": true, "eid": "z", "p3": false }
  ]
}
```

Three enums are generated with `dictionaryPackage = test`.

`TestDictionaryExternalIdAsCharacter` (level 0, `char` ids; `p1`, `p2`, `p4`, `p5` are optional
because `id2` lacks them, `p3` and `title` are present in both values):

```java
public enum TestDictionaryExternalIdAsCharacter implements Dictionary {
  id1('A', true, Optional.of(1L), Optional.of("1"), true, Optional.of(asList(true, false)), Optional.of(asList("test1", "test2")), "title1"),
  id2('z', true, Optional.empty(), Optional.empty(), false, Optional.empty(), Optional.empty(), "title2");

  private final char externalId;
  private final boolean enabled;

  private final Optional<Long> p1;
  private final Optional<String> p2;
  private final boolean p3;
  private final Optional<List> p4;
  private final Optional<List> p5;
  private final String title;

  public final Optional<Long> p1() { return p1; }
  // ... p2() .. p5(), title()

  TestDictionaryExternalIdAsCharacter( char externalId, boolean enabled, Optional<Long> p1, Optional<String> p2, boolean p3, Optional<List> p4, Optional<List> p5, String title ) {
    this.externalId = externalId;
    // ...
  }

  public static TestDictionaryExternalIdAsCharacter valueOf( int externalId ) {
    switch( externalId ) {
      case 65: return id1;
      case 122: return id2;
      default: throw new java.lang.IllegalArgumentException( "Unknown id " + externalId );
    }
  }

  // Dictionary stubs, cloneDictionary(), externalId()
}
```

`Child1` (level 1, `int` ids because `$externalIdAs` is not inherited, no properties):

```java
public enum Child1 implements Dictionary {
  sid11(10, true),
  sid12(11, true);
  // ...
}
```

`Child2` (level 2; `default` with eid `1000` appears twice in the tree and is emitted once;
`title` is required — both root values have it — so the missing values get `null`):

```java
public enum Child2 implements Dictionary {
  sid111(101, true, "t1"),
  sid112(102, true, null),
  default(1000, true, null),
  sid121(111, true, null);
  // ...
}
```

`Child2` does not compile because `default` is a Java keyword — choose value ids that are valid
identifiers.
