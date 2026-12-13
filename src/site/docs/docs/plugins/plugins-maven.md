---
title: Maven
slug: /plugins/maven
sidebar_position: 3
---

# Wirespec Maven Plugin

![Maven Central](https://img.shields.io/maven-central/v/community.flock.wirespec.plugin.maven/wirespec-maven-plugin)

The Wirespec Maven plugin allows you to seamlessly integrate Wirespec compilation into your Maven build process. This
enables you to automatically generate code from your Wirespec definitions whenever you build your project, ensuring that
your implementation code is always up-to-date with your specifications.

## Installation

To use the Wirespec Maven plugin, you need to add it to your `pom.xml` file. Here's how:

1. **Add the Plugin Dependency:**

```xml
<build>
    <plugins>
        <plugin>
            <groupId>community.flock.wirespec.plugin.maven</groupId>
            <artifactId>wirespec-maven-plugin</artifactId>
            <version>{{WIRESPEC_VERSION}}</version>
            <executions>
                <execution>
                    <id>typescript</id>
                    <goals>
                        <goal>compile</goal>
                    </goals>
                    <configuration>
                        <input>${project.basedir}/src/main/wirespec</input>
                        <output>${project.basedir}/src/main/typescript/generated</output>
                        <language>Kotlin</language>
                    </configuration>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>
```

2. **Run maven:**

```bash
mvn wirespec:compile
```

## Compile

The `compile` goal is the primary functionality of the Wirespec Maven plugin. It compiles Wirespec definition files into code in your target language.

### Usage

The compile mojo is already shown in the installation section above. Here's a more detailed example:

```xml
<plugin>
    <groupId>community.flock.wirespec.plugin.maven</groupId>
    <artifactId>wirespec-maven-plugin</artifactId>
    <version>{{WIRESPEC_VERSION}}</version>
    <executions>
        <execution>
            <id>wirespec-compile</id>
            <goals>
                <goal>compile</goal>
            </goals>
            <configuration>
                <input>${project.basedir}/src/main/wirespec</input>
                <output>${project.build.directory}/generated-sources/wirespec</output>
                <language>Java</language>
                <packageName>com.example.generated</packageName>
                <strict>true</strict>
                <shared>true</shared>
            </configuration>
        </execution>
    </executions>
</plugin>
```

### Parameters

The compile mojo supports the following parameters:

- **input** (required): Specifies the input files or directories. Multiple paths can be provided, separated by commas. Files can also be loaded from the classpath using the 'classpath:' prefix (e.g., 'classpath:wirespec/petstore.ws'), see [Wirespec files from the classpath](#wirespec-files-from-the-classpath).
- **output** (required): Specifies the output directory where generated code will be placed.
- **language** (required): The target language to compile to. An execution compiles to one language: add an execution
  per language to generate several. Supported languages are:
  - `Java`: Generate Java code
  - `Kotlin`: Generate Kotlin code
  - `TypeScript`: Generate TypeScript code
  - `Python`: Generate Python code
  - `Php`: Generate PHP code
  - `Wirespec`: Generate Wirespec code (useful for transformations)
  - `OpenAPIV2`: Generate OpenAPI v2 specifications
  - `OpenAPIV3`: Generate OpenAPI v3 specifications
  - `AsyncAPI`: Generate AsyncAPI specifications
- **packageName**: Package name for the generated code. Default is 'generated'.
- **strict**: Whether to invoke strict mode during compilation. Default is 'true'.
- **ignoreDefaults**: Whether to leave field default values out of the emitted code. Default is 'false'.
- **sync**: Whether to emit endpoint handlers, channels and rpc services as synchronous functions, see [Synchronous code](./plugins.md#synchronous-code). Default is 'false'.
- **shared**: Whether to emit shared Wirespec code. Default is 'true'.
- **sharedPackageName**: The package of the shared Wirespec code, instead of `community.flock.wirespec.<language>`, see [The package of the shared code](./plugins.md#the-package-of-the-shared-code). Used by `Java`, `Kotlin` and `Scala`.
- **specTitle**: The title of the spec, instead of the one it declares. Used by `OpenAPIV2`, `OpenAPIV3` and `AsyncAPI`, see [The title and version of the spec](./plugins.md#the-title-and-version-of-the-spec).
- **specVersion**: The version of the spec, instead of the one it declares, such as `${project.version}`. Used by `OpenAPIV2`, `OpenAPIV3` and `AsyncAPI`.
- **extensionClasses**: List of the IR extensions to apply to the intermediate representation before code generation, when the emitter is an `IrEmitter`. Each entry is the name of an [extension bundled with the plugin](./plugins.md#ir-extensions) (`Avro`, `GraphQLClient`, `Jackson`, `JvmBuilder`, `KotestDsl`, `KotlinxSerialization`, `RustSerde`, `SpringMappingAnnotations` or `SpringNativeHints`), which applies to the languages it supports, or the fully qualified name of an `IrExtension` class of your own.

### Wirespec files from the classpath

Start `input` with `classpath:` to compile Wirespec files from a jar instead of from your project, for example a
specification that the team owning the API publishes as an artifact. The input is either one file or a folder.

#### One file

When the path ends with `.ws`, the plugin compiles that one file. It is looked up on the classpath of the plugin, so add
the artifact that holds it as a `<dependency>` of the plugin:

```xml
<plugin>
    <groupId>community.flock.wirespec.plugin.maven</groupId>
    <artifactId>wirespec-maven-plugin</artifactId>
    <version>{{WIRESPEC_VERSION}}</version>
    <dependencies>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>petstore-spec</artifactId>
            <version>1.0.0</version>
        </dependency>
    </dependencies>
    <executions>
        <execution>
            <id>petstore</id>
            <goals>
                <goal>compile</goal>
            </goals>
            <configuration>
                <input>classpath:wirespec/petstore.ws</input>
                <output>${project.build.directory}/generated-sources/wirespec</output>
                <language>Java</language>
                <packageName>com.example.petstore</packageName>
            </configuration>
        </execution>
    </executions>
</plugin>
```

#### A folder

Any other path is a folder: the plugin compiles every `.ws` file in it and in its subfolders. The folder is looked up on
the compile classpath of your project, so in its `compile` and `provided` dependencies, and in the dependencies of the
plugin. A folder spread over several jars is compiled as a whole. Write the folder with slashes, `classpath:com/example/api`,
or as a package name, `classpath:com.example.api`:

```xml
<dependencies>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>api-specs</artifactId>
        <version>1.0.0</version>
    </dependency>
</dependencies>

<build>
    <plugins>
        <plugin>
            <groupId>community.flock.wirespec.plugin.maven</groupId>
            <artifactId>wirespec-maven-plugin</artifactId>
            <version>{{WIRESPEC_VERSION}}</version>
            <executions>
                <execution>
                    <id>api</id>
                    <goals>
                        <goal>compile</goal>
                    </goals>
                    <configuration>
                        <input>classpath:com/example/api</input>
                        <output>${project.build.directory}/generated-sources/wirespec</output>
                        <language>Java</language>
                        <packageName>com.example.api</packageName>
                    </configuration>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>
```

The build fails when the file or the folder is not on the classpath, or when the folder holds no `.ws` files.

:::note

The `compile` goal runs in the `generate-sources` phase, before Maven copies `src/main/resources` to `target/classes`.
The Wirespec files in the resources of your own project are not on the classpath yet: set `input` to their directory,
such as `${project.basedir}/src/main/resources/wirespec`.

:::

### Default values

The `compile` goal fails the build when the Wirespec files have [default values](../language/types.mdx#default-values)
and the `language` does not support them, such as Java. The failure message names the fields that have a default. Set
`ignoreDefaults` to generate the code without them.

Every execution compiles to one language, so the defaults stay where they are supported when only the executions of the
other languages set `ignoreDefaults`:

```xml
<executions>
    <execution>
        <id>wirespec-kotlin</id>
        <goals>
            <goal>compile</goal>
        </goals>
        <configuration>
            <input>${project.basedir}/src/main/wirespec</input>
            <output>${project.build.directory}/generated-sources/wirespec-kotlin</output>
            <language>Kotlin</language>
        </configuration>
    </execution>
    <execution>
        <id>wirespec-java</id>
        <goals>
            <goal>compile</goal>
        </goals>
        <configuration>
            <input>${project.basedir}/src/main/wirespec</input>
            <output>${project.build.directory}/generated-sources/wirespec-java</output>
            <language>Java</language>
            <!-- Java does not support defaults yet: leave them out instead of failing the build. -->
            <ignoreDefaults>true</ignoreDefaults>
        </configuration>
    </execution>
</executions>
```

The `convert` goal never fails on defaults: languages without default support leave them out. An invalid default in a
Wirespec file fails the build, also with `ignoreDefaults`. See [Default values](./plugins.md#default-values) for the
details.

### Running the Compile Goal

You can run the compile goal directly with:

```bash
mvn wirespec:compile
```

Or it will run automatically as part of the `generate-sources` phase during your normal build process.

### Applying IR extensions

[IR extensions](./plugins.md#ir-extensions) are registered with the `extensionClasses` parameter. The extensions
that Wirespec ships are bundled with the plugin: list them by name. Add the artifact of an extension of your own as a
plugin `<dependency>` and list its fully qualified class name. The built-in language targets always emit through the
IR pipeline:

```xml
<plugin>
    <groupId>community.flock.wirespec.plugin.maven</groupId>
    <artifactId>wirespec-maven-plugin</artifactId>
    <version>{{WIRESPEC_VERSION}}</version>
    <dependencies>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>my-extension</artifactId>
            <version>1.0.0</version>
        </dependency>
    </dependencies>
    <executions>
        <execution>
            <id>kotlin</id>
            <goals>
                <goal>compile</goal>
            </goals>
            <configuration>
                <input>${project.basedir}/src/main/wirespec</input>
                <output>${project.build.directory}/generated-sources</output>
                <language>Kotlin</language>
                <shared>false</shared>
                <extensionClasses>
                    <extensionClass>KotlinxSerialization</extensionClass>
                    <extensionClass>com.example.MyExtension</extensionClass>
                </extensionClasses>
            </configuration>
        </execution>
    </executions>
</plugin>
```

## Convert

The `convert` goal allows you to convert files from other formats to Wirespec format and then generate code in your target language. This is particularly useful for working with existing API specifications like OpenAPI.

### Usage

To use the convert mojo, add it to your `pom.xml` file with the `convert` goal:

```xml
<plugin>
    <groupId>community.flock.wirespec.plugin.maven</groupId>
    <artifactId>wirespec-maven-plugin</artifactId>
    <version>{{WIRESPEC_VERSION}}</version>
    <executions>
        <execution>
            <id>openapi</id>
            <goals>
                <goal>convert</goal>
            </goals>
            <configuration>
                <input>${project.basedir}/src/main/openapi/specification.json</input>
                <output>${project.build.directory}/generated-sources/openapi</output>
                <format>OpenAPIV3</format>
                <language>Java</language>
            </configuration>
        </execution>
    </executions>
</plugin>
```

### Parameters

In addition to the common parameters (input, output, language), the convert mojo has the following specific parameters:

- **format** (required): Specifies the format to convert from. Supported formats are:
  - `OpenAPIV2`: OpenAPI Specification version 2.0 (formerly Swagger)
  - `OpenAPIV3`: OpenAPI Specification version 3.0
  - `Avro`: Apache Avro schema format

The `input` of the `convert` goal is one file, which can also come from the classpath: `classpath:openapi/petstore.json`
is looked up on the classpath of the plugin, like [one Wirespec file](#one-file). Add the artifact that holds it as a
`<dependency>` of the plugin.

### Running the Convert Goal

You can run the convert goal directly with:

```bash
mvn wirespec:convert
```

Or it will run automatically as part of the `generate-sources` phase during your normal build process.

By default, all plugin goals (`compile` and `convert`) are bound to the `generate-sources` phase, and will
automatically run for any maven execution targeting a later phase (e.g. `mvn test` or `mvn install`)

## Advanced Configuration

### Source Directory

The `sourceDirectory` parameter allows you to specify a custom directory containing source files that need to be compiled before processing the Wirespec files. This is useful when you need to include custom preprocessors or other supporting code.

```xml
<configuration>
    <sourceDirectory>${project.basedir}/src/wirespec/kotlin</sourceDirectory>
    <!-- other configuration -->
</configuration>
```

When specified, the plugin will compile all Java and Kotlin files in this directory and add them to the classpath before processing the Wirespec files.

### Pre-Processing

The `preProcessor` parameter allows you to specify a class that preprocesses the input before it's converted by the Wirespec compiler. This class must implement a function from String to String and be available in the project's classpath.

```xml
<configuration>
    <preProcessor>com.example.MyPreProcessor</preProcessor>
    <!-- other configuration -->
</configuration>
```

The preprocessor class can be implemented in either Java or Kotlin:

**Kotlin Example:**

```kotlin
class MyPreProcessor : (String) -> String {
    override fun invoke(input: String): String {
        // Process the input and return the result
        return processedInput
    }
}
```

**Java Example:**

```java
public class MyPreProcessor implements Function<String, String> {
    @Override
    public String apply(String input) {
        // Process the input and return the result
        return processedInput;
    }
}
```

This is particularly useful when working with formats like OpenAPI, where you might want to filter or modify the specification before generating code.

## Bill of materials

Wirespec comes with a bill of materials (BOM). Importing this in the dependency manager of the `pom.xml` makes sure you
have access to a curated set of dependencies:

```xml

<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>community.flock.wirespec</groupId>
            <artifactId>wirespec-bom</artifactId>
            <version>{{WIRESPEC_VERSION}}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

```

:::caution

In a [Bill of Materials](https://maven.apache.org/guides/introduction/introduction-to-dependency-mechanism.html#Bill_of_Materials_.28BOM.29_POMs),
the `pluginManagement` section cannot be defined. As a result, even when using the BOM, you must explicitly specify a
version when adding the `wirespec-maven-plugin`.

:::
