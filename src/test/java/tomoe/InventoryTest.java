package tomoe;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class InventoryTest {
    @TempDir Path temp;
    private Path project;
    private Path xml;
    private Path data;

    @BeforeEach
    void createProject() throws IOException {
        temp = temp.toRealPath();
        project = Files.createDirectory(temp.resolve("Paper Sea.scriv"));
        xml = project.resolve("Paper Sea.scrivx");
        data = Files.createDirectories(project.resolve("Files/Data"));
    }

    private void binder(String items) throws IOException {
        Files.writeString(xml, "<ScrivenerProject Version=\"2.0\"><Binder>" + items
                + "</Binder></ScrivenerProject>");
    }

    private Path dataFile(String name, String text) throws IOException {
        Path path = data.resolve(name);
        Files.createDirectories(path.getParent());
        return Files.writeString(path, text);
    }

    @Test
    void hierarchyUsesOnlyDirectBinderChildrenAndPreservesNativeMetadata() throws Exception {
        binder("""
                <BinderItem UUID="m" Type="DraftFolder"><Title>Storage</Title><Children>
                  <BinderItem UUID="f" Type="Folder"><Title>Research</Title><Children>
                    <BinderItem UUID="s1" Type="Text"><Title>Écho</Title></BinderItem>
                    <BinderItem UUID="s2" Type="Text"><Title>Écho</Title>
                      <MetaData><BinderItem UUID="ignore"/></MetaData></BinderItem>
                  </Children></BinderItem>
                  <BinderItem UUID="blank" Type="Folder"><Title></Title></BinderItem>
                </Children></BinderItem>
                <BinderItem ID="r" Type="ResearchFolder"><Children>
                  <BinderItem UUID="odd" Type="FutureType"><Title>  x  </Title></BinderItem>
                </Children></BinderItem>
                <BinderItem UUID="trash" Type="TrashFolder"><Title>Pile</Title></BinderItem>
                """);
        var inv = ScrivenerReader.read(project);
        assertEquals(List.of("m", "f", "s1", "s2", "blank", "r", "odd", "trash"),
                inv.items().stream().map(Inventory.Item::nativeId).toList());
        assertEquals(Arrays.asList(null, 1, 2, 2, 1, null, 6, null),
                inv.items().stream().map(Inventory.Item::parentKey).toList());
        assertEquals(List.of(0, 0, 0, 1, 1, 1, 0, 2),
                inv.items().stream().map(Inventory.Item::position).toList());
        assertEquals(Arrays.asList("Storage", "Research", "Écho", "Écho", "", null, "  x  ", "Pile"),
                inv.items().stream().map(Inventory.Item::title).toList());
        assertEquals("FutureType", inv.items().get(6).type());
        assertEquals("Paper Sea", inv.project().displayName());
        assertEquals("Paper Sea.scrivx", inv.project().binder());
        assertEquals(0, inv.issues().size());
        assertEquals(inv, ScrivenerReader.read(xml));
    }

    @Test
    void rolesFormatsAccessAndOwnersReconcileWithSummary() throws Exception {
        String id = "aaaabbbb-0000-4000-8000-000000000001";
        binder("<BinderItem UUID=\"" + id + "\" Type=\"Folder\"/><BinderItem UUID=\"map\" Type=\"PDF\"/>");
        String owner = id.toUpperCase(java.util.Locale.ROOT);
        for (String name : List.of("content.rtf", "notes.rtf", "synopsis.txt", "odd.data", "old/content.rtf")) {
            dataFile(owner + "/" + name, name.equals("synopsis.txt") ? "" : "x");
        }
        dataFile("map/content.pdf", "%PDF");
        dataFile("detached/content.rtf", "paper");
        dataFile("loose file", "paper");
        Files.createDirectories(project.resolve("Snapshots/old"));
        Files.writeString(project.resolve("Snapshots/old/content.rtf"), "excluded");
        var inv = ScrivenerReader.read(project);
        var files = inv.files();
        assertEquals(List.of("primary", "notes", "unknown", "unknown", "synopsis", "unknown", "unknown", "attachment"),
                files.stream().map(Inventory.DataFile::role).toList());
        assertEquals(Arrays.asList("rtf", "rtf", "data", "rtf", "txt", "rtf", null, "pdf"),
                files.stream().map(Inventory.DataFile::format).toList());
        assertEquals(0L, files.get(4).size());
        assertEquals("empty", files.get(4).access());
        assertEquals(files.subList(0, 5).stream().map(Inventory.DataFile::path).toList(),
                inv.items().getFirst().files());
        assertEquals(new Inventory.Summary(2, Map.of("Folder", 1, "PDF", 1), 8,
                Map.of("readable", 7, "empty", 1, "inaccessible", 0, "skipped", 0), 2, 0, 0), inv.summary());
    }

    @Test
    void duplicateMissingAndUnsafeIdsDoNotClaimFiles() throws Exception {
        binder("""
                <BinderItem UUID="same"/><BinderItem UUID="same"/>
                <BinderItem/><BinderItem UUID="../../../outside"/>
                """);
        dataFile("same/content.rtf", "x");
        var outside = Files.createDirectory(temp.resolve("outside"));
        Files.writeString(outside.resolve("content.rtf"), "Outside the package");
        var inv = ScrivenerReader.read(project);
        assertEquals(4, inv.items().size());
        assertEquals(4, inv.issues().size());
        assertEquals(1, inv.summary().ambiguousFiles());
        assertEquals(0, inv.summary().unassociatedFiles());
        assertEquals(1, inv.summary().dataFiles());
        assertEquals(List.of(1, 2), inv.files().getFirst().candidateItemKeys());
        assertTrue(inv.items().stream().allMatch(i -> i.files().isEmpty()));
        assertNull(inv.items().get(3).nativeId());
        var unsafe = inv.issues().stream().filter(i -> i.reason().contains("Unsafe")).findFirst().orElseThrow();
        assertEquals(4, unsafe.itemKey());
    }

    @Test
    void symlinksAreSkippedAtEveryBoundary() throws Exception {
        binder("<BinderItem UUID=\"map\"/>");
        Path outside = Files.createDirectory(temp.resolve("outside"));
        Path sentinel = Files.writeString(outside.resolve("outside-only.txt"), "secret");
        Path folder = Files.createDirectory(data.resolve("map"));
        Files.createSymbolicLink(folder.resolve("content.rtf"), sentinel);
        Files.createSymbolicLink(data.resolve("linked-dir"), outside);
        Files.createSymbolicLink(project.resolve("linked.scrivx"), xml);
        var inv = ScrivenerReader.read(project);
        assertEquals(2, inv.summary().filesByAccess().get("skipped"));
        assertEquals(3, inv.issues().size());
        assertTrue(inv.files().stream().noneMatch(f -> f.path().contains("outside-only")));
        assertThrows(ScanFailure.class, () -> ScrivenerReader.read(project.resolve("linked.scrivx")));
        var alias = Files.createSymbolicLink(temp.resolve("alias.scriv"), project);
        assertThrows(ScanFailure.class, () -> ScrivenerReader.read(alias.resolve(xml.getFileName())));

        Files.move(data, project.resolve("displaced"));
        Files.createSymbolicLink(data, outside);
        inv = ScrivenerReader.read(xml);
        assertTrue(inv.files().isEmpty());
        assertEquals("Files/Data", inv.issues().getFirst().path());
        assertTrue(inv.issues().getFirst().reason().contains("symbolic link"));

        Files.move(project.resolve("Files"), project.resolve("elsewhere"));
        Files.createSymbolicLink(project.resolve("Files"), project.resolve("elsewhere"));
        assertEquals("Files", ScrivenerReader.read(xml).issues().getFirst().path());
    }

    @Test
    void unreadableRegularFileIsDistinctFromBlankAndAbsent() throws Exception {
        binder("<BinderItem UUID=\"x\"/><BinderItem UUID=\"blank\"/>");
        Path file = dataFile("x/notes.rtf", "paper");
        var permissions = Files.getPosixFilePermissions(file);
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
            assumeFalse(Files.isReadable(file), "Privileged process can still read this file");
            var inv = ScrivenerReader.read(project);
            assertEquals("inaccessible", inv.files().getFirst().access());
            assertEquals(5L, inv.files().getFirst().size());
            assertEquals(1, inv.issues().size());
            assertTrue(inv.items().getLast().files().isEmpty());
        } finally {
            Files.setPosixFilePermissions(file, permissions);
        }
    }

    @Test
    void missingDataIsIncompleteAndLegacyLayoutIsFatal() throws Exception {
        binder("<BinderItem UUID=\"x\"/>");
        Files.delete(data);
        var inv = ScrivenerReader.read(project);
        assertEquals(1, inv.items().size());
        assertEquals("Files/Data", inv.issues().getFirst().path());
        Files.createDirectory(project.resolve("Files/Docs"));
        assertTrue(assertThrows(ScanFailure.class, () -> ScrivenerReader.read(project))
                .getMessage().contains("Files/Docs"));
    }

    @Test
    void binderSelectionRequiresOneCandidateOrAnExplicitFilename() throws Exception {
        assertTrue(assertThrows(ScanFailure.class, () -> ScrivenerReader.read(project))
                .getMessage().contains("No regular .scrivx"));
        binder("<BinderItem UUID=\"x\"/>");
        Files.copy(xml, project.resolve("Copy.scrivx"));
        assertTrue(assertThrows(ScanFailure.class, () -> ScrivenerReader.read(project))
                .getMessage().contains("explicitly"));
        assertEquals(1, ScrivenerReader.read(xml).summary().binderItems());
    }

    @ParameterizedTest
    @ValueSource(strings = {"<ScrivenerProject>", "<unrelated/>", "<ScrivenerProject/>",
            "<ScrivenerProject><Binder/><Binder/></ScrivenerProject>",
            "<ScrivenerProject Version='1.0'><Binder/></ScrivenerProject>",
            "<!DOCTYPE ScrivenerProject><ScrivenerProject><Binder/></ScrivenerProject>",
            "<!DOCTYPE ScrivenerProject [<!ENTITY entry SYSTEM 'urn:tomoe:fixture'>]>"
                    + "<ScrivenerProject><Binder><BinderItem><Title>&entry;</Title></BinderItem></Binder></ScrivenerProject>"})
    void rejectsMalformedUnsupportedAndProhibitedXml(String source) throws Exception {
        Files.writeString(xml, source);
        assertThrows(ScanFailure.class, () -> ScrivenerReader.read(project));
    }
}
