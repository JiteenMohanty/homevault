package com.hddcloud.backend.web;

import com.hddcloud.backend.security.SafePathResolver;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
public class DownloadController {

    private static final Logger log = LoggerFactory.getLogger(DownloadController.class);
    private static final MediaType APPLICATION_ZIP = MediaType.parseMediaType("application/zip");
    private static final int BUFFER_SIZE = 8192;

    private final SafePathResolver pathResolver;

    public DownloadController(SafePathResolver pathResolver) {
        this.pathResolver = pathResolver;
    }

    @GetMapping("/api/download")
    public ResponseEntity<StreamingResponseBody> download(
            @RequestParam String path,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader) {
        Path resolved = pathResolver.resolve(path);
        if (!Files.isRegularFile(resolved)) {
            throw new NotFoundException("Not a file: " + path);
        }

        long fileSize;
        try {
            fileSize = Files.size(resolved);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Optional<ByteRange> range = RangeParser.parse(rangeHeader, fileSize);
        ByteRange slice = range.orElse(new ByteRange(0, fileSize - 1));
        HttpStatus status = range.isPresent() ? HttpStatus.PARTIAL_CONTENT : HttpStatus.OK;

        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(resolved.getFileName().toString(), StandardCharsets.UTF_8)
                .build();

        StreamingResponseBody body = out -> streamRange(resolved, slice, out);

        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
                .contentType(probeMediaType(resolved))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .contentLength(slice.length());

        if (status == HttpStatus.PARTIAL_CONTENT) {
            builder.header(HttpHeaders.CONTENT_RANGE, "bytes " + slice.start() + "-" + slice.end() + "/" + fileSize);
        }

        return builder.body(body);
    }

    @GetMapping("/api/zip")
    public ResponseEntity<StreamingResponseBody> zip(@RequestParam String path) {
        Path resolved = pathResolver.resolve(path);
        if (!Files.isDirectory(resolved)) {
            throw new NotFoundException("Not a directory: " + path);
        }

        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(resolved.getFileName().toString() + ".zip", StandardCharsets.UTF_8)
                .build();

        StreamingResponseBody body = out -> writeZip(resolved, out);

        return ResponseEntity.ok()
                .contentType(APPLICATION_ZIP)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(body);
    }

    private void streamRange(Path file, ByteRange slice, OutputStream out) {
        try (SeekableByteChannel channel = Files.newByteChannel(file, StandardOpenOption.READ)) {
            channel.position(slice.start());
            try (InputStream in = Channels.newInputStream(channel)) {
                long remaining = slice.length();
                byte[] buffer = new byte[BUFFER_SIZE];
                while (remaining > 0) {
                    int toRead = (int) Math.min(buffer.length, remaining);
                    int read = in.read(buffer, 0, toRead);
                    if (read == -1) {
                        break;
                    }
                    out.write(buffer, 0, read);
                    remaining -= read;
                }
            }
            out.flush();
        } catch (IOException e) {
            log.info("Download stream for {} ended early: {}", file, e.getMessage());
        }
    }

    private void writeZip(Path folder, OutputStream responseOut) {
        try (ZipOutputStream zos = new ZipOutputStream(responseOut)) {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!FileVisibility.isVisible(dir)) {
                        return dir.equals(folder) ? FileVisitResult.CONTINUE : FileVisitResult.SKIP_SUBTREE;
                    }
                    if (!dir.equals(folder)) {
                        writeDirectoryEntry(zos, folder, dir);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (FileVisibility.isVisible(file)) {
                        writeFileEntry(zos, folder, file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    log.info("Skipping {} in zip: {}", file, exc.getMessage());
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.info("Zip download for {} ended early: {}", folder, e.getMessage());
        }
    }

    private void writeDirectoryEntry(ZipOutputStream zos, Path root, Path dir) {
        try {
            zos.putNextEntry(new ZipEntry(zipEntryName(root, dir) + "/"));
            zos.closeEntry();
        } catch (IOException e) {
            log.info("Skipping directory entry {} in zip: {}", dir, e.getMessage());
        }
    }

    private void writeFileEntry(ZipOutputStream zos, Path root, Path file) {
        try {
            zos.putNextEntry(new ZipEntry(zipEntryName(root, file)));
            try (InputStream in = Files.newInputStream(file)) {
                in.transferTo(zos);
            }
            zos.closeEntry();
        } catch (IOException e) {
            log.info("Skipping {} in zip: {}", file, e.getMessage());
        }
    }

    private String zipEntryName(Path root, Path entry) {
        return root.relativize(entry).toString().replace('\\', '/');
    }

    private MediaType probeMediaType(Path file) {
        try {
            String contentType = Files.probeContentType(file);
            return contentType != null ? MediaType.parseMediaType(contentType) : MediaType.APPLICATION_OCTET_STREAM;
        } catch (IOException | RuntimeException e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
