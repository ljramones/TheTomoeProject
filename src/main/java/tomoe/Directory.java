package tomoe;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.READ;

/** All lookups are relative to an open directory and refuse symbolic links. */
record Directory(SecureDirectoryStream<Path> stream) implements AutoCloseable {
    static Directory open(Path path) throws IOException {
        Path absolute = path.toAbsolutePath();
        var root = Files.newDirectoryStream(absolute.getRoot());
        if (!(root instanceof SecureDirectoryStream<Path> secure)) {
            root.close();
            throw new IOException("Secure directory streams unavailable");
        }
        var current = new Directory(secure);
        try {
            for (Path name : absolute) {
                Directory next = current.child(name);
                current.close();
                current = next;
            }
            return current;
        } catch (IOException e) {
            current.close();
            throw e;
        }
    }

    Directory child(Path name) throws IOException {
        return new Directory(stream.newDirectoryStream(name, NOFOLLOW_LINKS));
    }

    BasicFileAttributes attributes(Path name) throws IOException {
        return stream.getFileAttributeView(name, BasicFileAttributeView.class, NOFOLLOW_LINKS)
                .readAttributes();
    }

    InputStream read(Path name) throws IOException {
        return Channels.newInputStream(stream.newByteChannel(name, Set.of(READ, NOFOLLOW_LINKS)));
    }

    List<Path> names() throws IOException {
        var names = new ArrayList<Path>();
        try {
            for (Path entry : stream) names.add(entry.getFileName());
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        names.sort(Comparator.comparing(Path::toString));
        return names;
    }

    @Override
    public void close() throws IOException {
        stream.close();
    }
}
