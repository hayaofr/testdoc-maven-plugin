package gca.caps.doc.maven.plugin;

public enum TestType {
    UNIT_TEST("src/test/java", "Test.java"),
    INTEGRATION_TEST("src/it/java", "IT.java"),
    ;

    private final String directory;
    private final String extension;

    TestType(String directory, String extension) {
        this.directory = directory;
        this.extension = extension;
    }

    public String getDirectory() {
        return directory;
    }

    public String getExtension() {
        return extension;
    }
}
