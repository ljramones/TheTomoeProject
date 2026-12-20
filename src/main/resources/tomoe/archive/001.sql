CREATE TABLE archive (universe TEXT NOT NULL, uuid TEXT NOT NULL);
CREATE TABLE project (
 id INTEGER PRIMARY KEY, alias TEXT NOT NULL UNIQUE, root TEXT NOT NULL UNIQUE,
 source TEXT NOT NULL, binder TEXT REFERENCES binder(id)
);
CREATE TABLE binder (
 id TEXT PRIMARY KEY, project INTEGER NOT NULL REFERENCES project(id),
 inventory TEXT NOT NULL
);
CREATE TABLE occurrence (
 id TEXT PRIMARY KEY, project INTEGER NOT NULL REFERENCES project(id), identity TEXT NOT NULL,
 head TEXT REFERENCES revision(id), present INTEGER NOT NULL DEFAULT 1, UNIQUE(project,identity)
);
CREATE TABLE payload (
 id INTEGER PRIMARY KEY, digest TEXT NOT NULL UNIQUE, raw TEXT NOT NULL, normalized TEXT NOT NULL, words INTEGER NOT NULL
);
CREATE TABLE paragraph (
 payload INTEGER NOT NULL REFERENCES payload(id), n INTEGER NOT NULL, raw TEXT NOT NULL,
 folded TEXT NOT NULL, nonblank INTEGER NOT NULL, PRIMARY KEY(payload,n)
);
CREATE TABLE revision (
 id TEXT PRIMARY KEY, occurrence TEXT NOT NULL REFERENCES occurrence(id), fingerprint TEXT, version TEXT NOT NULL,
 binder TEXT NOT NULL REFERENCES binder(id), location TEXT NOT NULL, path TEXT NOT NULL, branch TEXT NOT NULL, role TEXT NOT NULL, format TEXT, access TEXT NOT NULL,
 status TEXT NOT NULL, extraction_reason TEXT, reasons TEXT NOT NULL, title TEXT, folded_title TEXT NOT NULL, payload INTEGER REFERENCES payload(id)
);
CREATE TABLE label (
 occurrence TEXT NOT NULL REFERENCES occurrence(id), name TEXT NOT NULL, PRIMARY KEY(occurrence,name)
);
CREATE INDEX revision_occurrence ON revision(occurrence);
CREATE INDEX occurrence_project ON occurrence(project,present);
CREATE VIEW current_file AS
 SELECT p.alias,p.id AS project,o.id AS occurrence,r.id AS revision,r.fingerprint,r.version,
 r.location,r.path,r.branch,r.role,r.format,r.access,r.status,r.reasons,r.title,r.folded_title,r.payload
 FROM occurrence o JOIN project p ON p.id=o.project JOIN revision r ON r.id=o.head WHERE o.present=1;
PRAGMA user_version=1;
