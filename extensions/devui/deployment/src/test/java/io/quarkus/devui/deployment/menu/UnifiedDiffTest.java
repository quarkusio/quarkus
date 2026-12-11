package io.quarkus.devui.deployment.menu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UnifiedDiffTest {

    @TempDir
    Path dir;

    @Test
    void modifiesCreatesAndDeletesFiles() throws Exception {
        write("pom.xml", "<project>\n  <version>3.1.0</version>\n  <name>app</name>\n</project>\n");
        write("src/main/java/A.java", "import javax.inject.Inject;\nclass A {}\n");
        write("old.txt", "gone\n");
        String patch = """
                diff --git a/pom.xml b/pom.xml
                index 1111111..2222222 100644
                --- a/pom.xml
                +++ b/pom.xml
                @@ -1,4 +1,4 @@
                 <project>
                -  <version>3.1.0</version>
                +  <version>3.2.0</version>
                   <name>app</name>
                 </project>
                diff --git a/src/main/java/A.java b/src/main/java/A.java
                --- a/src/main/java/A.java
                +++ b/src/main/java/A.java
                @@ -1,2 +1,2 @@
                -import javax.inject.Inject;
                +import jakarta.inject.Inject;
                 class A {}
                diff --git a/new.txt b/new.txt
                new file mode 100644
                --- /dev/null
                +++ b/new.txt
                @@ -0,0 +1,2 @@
                +hello
                +world
                diff --git a/old.txt b/old.txt
                deleted file mode 100644
                --- a/old.txt
                +++ /dev/null
                @@ -1 +0,0 @@
                -gone
                """;

        assertThat(UnifiedDiff.apply(dir, patch))
                .containsExactly("pom.xml", "src/main/java/A.java", "new.txt", "old.txt");
        assertThat(read("pom.xml")).isEqualTo("<project>\n  <version>3.2.0</version>\n  <name>app</name>\n</project>\n");
        assertThat(read("src/main/java/A.java")).isEqualTo("import jakarta.inject.Inject;\nclass A {}\n");
        assertThat(read("new.txt")).isEqualTo("hello\nworld\n");
        assertThat(dir.resolve("old.txt")).doesNotExist();
    }

    @Test
    void appliesSeveralHunksAndKeepsCrlf() throws Exception {
        write("a.txt", "1\r\n2\r\n3\r\n4\r\n5\r\n6\r\n7\r\n8\r\n");
        String patch = "diff --git a/a.txt b/a.txt\n--- a/a.txt\n+++ b/a.txt\n"
                + "@@ -1,2 +1,2 @@\n-1\r\n+one\r\n 2\r\n"
                + "@@ -7,2 +7,3 @@\n 7\r\n 8\r\n+9\r\n";

        UnifiedDiff.apply(dir, patch);

        assertThat(read("a.txt")).isEqualTo("one\r\n2\r\n3\r\n4\r\n5\r\n6\r\n7\r\n8\r\n9\r\n");
    }

    @Test
    void handlesMissingNewlineAtEndOfFile() throws Exception {
        write("a.txt", "a\nb");
        String patch = "diff --git a/a.txt b/a.txt\n--- a/a.txt\n+++ b/a.txt\n"
                + "@@ -1,2 +1,2 @@\n a\n-b\n\\ No newline at end of file\n+c\n";

        UnifiedDiff.apply(dir, patch);

        assertThat(read("a.txt")).isEqualTo("a\nc\n");
    }

    @Test
    void removesNewlineAtEndOfFile() throws Exception {
        write("a.txt", "a\nb\n");
        String patch = "diff --git a/a.txt b/a.txt\n--- a/a.txt\n+++ b/a.txt\n"
                + "@@ -1,2 +1,2 @@\n a\n-b\n+c\n\\ No newline at end of file\n";

        UnifiedDiff.apply(dir, patch);

        assertThat(read("a.txt")).isEqualTo("a\nc");
    }

    @Test
    void renamesFiles() throws Exception {
        write("src/main/java/a/A.java", "package a;\nclass A {}\n");
        write("src/main/java/a/B.java", "package a;\nclass B {}\n");
        String patch = """
                diff --git a/src/main/java/a/A.java b/src/main/java/b/A.java
                similarity index 50%
                rename from src/main/java/a/A.java
                rename to src/main/java/b/A.java
                --- a/src/main/java/a/A.java
                +++ b/src/main/java/b/A.java
                @@ -1,2 +1,2 @@
                -package a;
                +package b;
                 class A {}
                diff --git a/src/main/java/a/B.java b/src/main/java/b/B.java
                similarity index 100%
                rename from src/main/java/a/B.java
                rename to src/main/java/b/B.java
                """;

        assertThat(UnifiedDiff.apply(dir, patch)).containsExactly("src/main/java/b/A.java", "src/main/java/b/B.java");
        assertThat(read("src/main/java/b/A.java")).isEqualTo("package b;\nclass A {}\n");
        assertThat(read("src/main/java/b/B.java")).isEqualTo("package a;\nclass B {}\n");
        assertThat(dir.resolve("src/main/java/a/A.java")).doesNotExist();
        assertThat(dir.resolve("src/main/java/a/B.java")).doesNotExist();
    }

    @Test
    void createsExecutableFiles() throws Exception {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        String patch = "diff --git a/mvnw b/mvnw\nnew file mode 100755\n--- /dev/null\n+++ b/mvnw\n@@ -0,0 +1 @@\n+#!/bin/sh\n";

        UnifiedDiff.apply(dir, patch);

        assertThat(read("mvnw")).isEqualTo("#!/bin/sh\n");
        assertThat(Files.isExecutable(dir.resolve("mvnw"))).isTrue();
    }

    @Test
    void changesNothingWhenOneFileDoesNotMatch() throws Exception {
        write("a.txt", "a\n");
        write("b.txt", "changed by the user\n");
        String patch = "diff --git a/a.txt b/a.txt\n--- a/a.txt\n+++ b/a.txt\n@@ -1 +1 @@\n-a\n+A\n"
                + "diff --git a/b.txt b/b.txt\n--- a/b.txt\n+++ b/b.txt\n@@ -1 +1 @@\n-b\n+B\n";

        assertThatThrownBy(() -> UnifiedDiff.apply(dir, patch))
                .isInstanceOf(UnifiedDiff.PatchException.class)
                .hasMessageContaining("b.txt has changed");
        assertThat(read("a.txt")).isEqualTo("a\n");
    }

    @Test
    void rejectsPathsOutsideOfTheProject() {
        String patch = "diff --git a/../evil b/../evil\n--- /dev/null\n+++ b/../evil\n@@ -0,0 +1 @@\n+x\n";

        assertThatThrownBy(() -> UnifiedDiff.apply(dir, patch))
                .isInstanceOf(UnifiedDiff.PatchException.class)
                .hasMessageContaining("outside of the project");
    }

    private void write(String path, String content) throws Exception {
        Path p = dir.resolve(path);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    private String read(String path) throws Exception {
        return Files.readString(dir.resolve(path));
    }
}
