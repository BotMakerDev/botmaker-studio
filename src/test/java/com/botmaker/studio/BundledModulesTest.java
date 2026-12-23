// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.module.Configuration;
import java.lang.module.ModuleFinder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The installed Studio runs on a Java linked from the pom's {@code <addModules>}, so a JDK module one of BotMaker's
 * jars uses and the list lacks fails only once installed: {@code jdk.management} was missing until 2026-12-22, and no
 * installed Studio could list the emulators.
 */
class BundledModulesTest {

    private static final Pattern ADDED = Pattern.compile("<addModule>([^<]+)</addModule>");
    /** A line of {@code jdeps -s}: {@code botmaker-shared.jar -> java.desktop}. */
    private static final Pattern NEEDS = Pattern.compile("(?m)-> ((?:java|jdk)\\.[a-z.]+)\\s*$");

    @Test
    void theBundledJavaHoldsEveryModuleBotMakersJarsUse() throws Exception {
        Set<String> needed = modulesUsedBy(botMakerClasspath());
        assertFalse(needed.isEmpty(), "jdeps named no module");

        Set<String> missing = new TreeSet<>(needed);
        missing.removeAll(bundled());
        missing.remove("jdk.jsobject");   // a JDK module up to Java 25 only; OpenJFX's own jar brings it to Studio
        assertEquals(Set.of(), missing, "add these to pom.xml's <addModules>");
    }

    /** What jlink links: the pom's modules and everything they require. */
    private static Set<String> bundled() throws Exception {
        Set<String> roots = ADDED.matcher(Files.readString(Path.of("pom.xml"))).results()
                .map(added -> added.group(1)).collect(Collectors.toSet());
        return Configuration.empty().resolve(ModuleFinder.ofSystem(), ModuleFinder.of(), roots).modules().stream()
                .map(module -> module.name()).collect(Collectors.toSet());
    }

    /** Studio's own classes and every BotMaker jar it ships. */
    private static List<String> botMakerClasspath() {
        List<String> ours = Pattern.compile(Pattern.quote(File.pathSeparator))
                .splitAsStream(System.getProperty("java.class.path"))
                .filter(entry -> Path.of(entry).endsWith(Path.of("target", "classes"))
                        || Path.of(entry).getFileName().toString().startsWith("botmaker-"))
                .filter(entry -> Files.exists(Path.of(entry)))
                .toList();
        assertFalse(ours.stream().noneMatch(entry -> entry.contains("botmaker-shared")), "shared is not among " + ours);
        return ours;
    }

    private static Set<String> modulesUsedBy(List<String> classpath) {
        ToolProvider jdeps = ToolProvider.findFirst("jdeps").orElseThrow();
        List<String> arguments = new ArrayList<>(List.of("-s", "--ignore-missing-deps", "--multi-release", "25"));
        arguments.addAll(classpath);
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int exit = jdeps.run(new PrintWriter(out, true), new PrintWriter(err, true), arguments.toArray(String[]::new));
        assertEquals(0, exit, () -> out + "\n" + err);
        return NEEDS.matcher(out.toString()).results().map(line -> line.group(1))
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
