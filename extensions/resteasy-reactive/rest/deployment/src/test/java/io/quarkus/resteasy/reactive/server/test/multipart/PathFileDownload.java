package io.quarkus.resteasy.reactive.server.test.multipart;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jboss.resteasy.reactive.multipart.FileDownload;

public class PathFileDownload implements FileDownload {
    private final String partName;
    private final File file;
    private final String fileName;
    private final String contentType;
    private final String charSet;

    public PathFileDownload(File file) {
        this(null, file);
    }

    public PathFileDownload(String partName, File file) {
        this(partName, file, file.getName(), null, null);
    }

    public PathFileDownload(String partName, File file, String fileName, String contentType, String charSet) {
        this.partName = partName;
        this.file = file;
        this.fileName = fileName;
        this.contentType = contentType;
        this.charSet = charSet;
    }

    @Override
    public String name() {
        return partName;
    }

    @Override
    public Path filePath() {
        return file.toPath();
    }

    @Override
    public String fileName() {
        return fileName;
    }

    @Override
    public long size() {
        try {
            return Files.size(file.toPath());
        } catch (IOException e) {
            throw new RuntimeException("Failed to get size", e);
        }
    }

    @Override
    public String contentType() {
        return contentType;
    }

    @Override
    public String charSet() {
        return charSet;
    }
}
