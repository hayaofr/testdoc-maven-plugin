package gca.caps.doc.maven.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TestDocMojoFullTest {


    @TempDir
    Path tempDir;

    @Test
    void testMultiModuleProject() throws Exception {
        File pom = new File("src/test/resources/test-multi-module-project/pom.xml");
        MavenProjectLoader.SimpleProject project = MavenProjectLoader.loadProject(pom);
        TestDocMojo mojo = new TestDocMojo();
        Path outputDir = tempDir.resolve("test-docs");

        mojo.setOutputDirectory(outputDir.toFile());
        mojo.execute(project.basedir(), project.model());

        // ───────────────────────────────
        // 4️⃣ Vérifications
        // ───────────────────────────────
        Path docsRoot = tempDir.resolve("test-docs");
        assertTrue(Files.exists(docsRoot), "Répertoire test-docs manquant");
        assertTrue(Files.exists(docsRoot.resolve("index.md")), "index.md global manquant");

        // module-a
        Path moduleAIndex = docsRoot.resolve("module-a/index.md");
        Path moduleADoc1 = docsRoot.resolve("module-a/SampleIT.md");
        Path moduleADoc2 = docsRoot.resolve("module-a/SampleTest.md");
        assertTrue(Files.exists(moduleAIndex), "index.md module-a manquant");
        assertTrue(Files.exists(moduleADoc1), "SampleIT.md manquant dans module-a");
        assertTrue(Files.exists(moduleADoc2), "SampleTest.md manquant dans module-a");


        var expectedResultModuleADoc1 = readResourceFile("module-a-sample-it-expected-file.md");
        var contentModuleADoc1 = Files.readString(moduleADoc1).trim();
        assertThat(contentModuleADoc1).isEqualToNormalizingNewlines(expectedResultModuleADoc1);

        var expectedResultModuleADoc2 = readResourceFile("module-a-sample-test-expected-file.md");
        var contentModuleADoc2 = Files.readString(moduleADoc2).trim();
        assertThat(contentModuleADoc2).isEqualToNormalizingNewlines(expectedResultModuleADoc2);


        // module-b
        Path moduleBIndex = docsRoot.resolve("module-b/index.md");
        Path moduleBDoc1 = docsRoot.resolve("module-b/SampleIT.md");
        Path moduleBDoc2 = docsRoot.resolve("module-b/SampleTest.md");
        assertTrue(Files.exists(moduleBIndex), "index.md module-b manquant");
        assertTrue(Files.exists(moduleBDoc1), "SampleIT.md manquant dans module-b");
        assertTrue(Files.exists(moduleBDoc2), "SampleTest.md manquant dans module-b");

        var expectedResultModuleBDoc1 = readResourceFile("module-b-sample-it-expected-file.md");
        var contentModuleBDoc1 = Files.readString(moduleBDoc1).trim();
        assertThat(contentModuleBDoc1).isEqualToNormalizingNewlines(expectedResultModuleBDoc1);

        var expectedResultModuleBDoc2 = readResourceFile("module-b-sample-test-expected-file.md");
        var contentModuleBDoc2 = Files.readString(moduleBDoc2).trim();
        assertThat(contentModuleBDoc2).isEqualToNormalizingNewlines(expectedResultModuleBDoc2);

    }

    @Test
    void testSimpleProject() throws Exception {
        File pom = new File("src/test/resources/test-simple-project/pom.xml");
        MavenProjectLoader.SimpleProject project = MavenProjectLoader.loadProject(pom);
        TestDocMojo mojo = new TestDocMojo();
        Path outputDir = tempDir.resolve("test-docs");

        mojo.setOutputDirectory(outputDir.toFile());
        mojo.execute(project.basedir(), project.model());

        // ───────────────────────────────
        // 4️⃣ Vérifications
        // ───────────────────────────────
        Path docsRoot = tempDir.resolve("test-docs");
        assertTrue(Files.exists(docsRoot), "Répertoire test-docs manquant");
        assertTrue(Files.exists(docsRoot.resolve("index.md")), "index.md global manquant");

        Path doc1 = docsRoot.resolve("SampleIT.md");
        Path doc2 = docsRoot.resolve("SampleTest.md");
        assertTrue(Files.exists(doc1), "SampleIT.md manquant");
        assertTrue(Files.exists(doc2), "SampleTest.md manquant");

        var expectedResultDoc1 = readResourceFile("simple-project-sample-it-expected-file.md");
        var contentDoc1 = Files.readString(doc1).trim();
        assertThat(contentDoc1).isEqualToNormalizingNewlines(expectedResultDoc1);

        var expectedResultDoc2 = readResourceFile("simple-project-sample-test-expected-file.md");
        var contentDoc2 = Files.readString(doc2).trim();
        assertThat(contentDoc2).isEqualToNormalizingNewlines(expectedResultDoc2);

    }

    private static String readResourceFile(String resourcePath) throws IOException, URISyntaxException {
        Path path = Path.of(TestDocMojoFullTest.class.getClassLoader().getResource(resourcePath).toURI());
        return Files.readString(path).trim();
    }

}
