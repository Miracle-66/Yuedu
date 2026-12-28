-- Target contract for the production store; not automatically installed by Lab.
PRAGMA foreign_keys=ON;
CREATE TABLE book(id TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, origin TEXT NOT NULL);
CREATE TABLE edition(id TEXT PRIMARY KEY NOT NULL, book TEXT NOT NULL REFERENCES book(id), units INTEGER NOT NULL CHECK(units>0), norm INTEGER NOT NULL);
CREATE TABLE local_file(edition TEXT PRIMARY KEY NOT NULL REFERENCES edition(id), path TEXT NOT NULL, encoding TEXT NOT NULL, index_version INTEGER NOT NULL);
CREATE TABLE chapter(edition TEXT REFERENCES edition(id), ruleset TEXT NOT NULL, start INTEGER NOT NULL, title TEXT NOT NULL, PRIMARY KEY(edition,ruleset,start));
CREATE TABLE checkpoint(profile TEXT NOT NULL, edition TEXT REFERENCES edition(id), state_json TEXT NOT NULL, PRIMARY KEY(profile,edition));
CREATE TABLE bookmark(id TEXT PRIMARY KEY NOT NULL, edition TEXT REFERENCES edition(id), pos INTEGER NOT NULL, label TEXT NOT NULL, deleted INTEGER NOT NULL DEFAULT 0);
CREATE TABLE reading_session(id TEXT PRIMARY KEY NOT NULL, book TEXT REFERENCES book(id), device TEXT NOT NULL, started_ms INTEGER NOT NULL, active_ms INTEGER NOT NULL CHECK(active_ms>=0));
CREATE TABLE imported(source TEXT NOT NULL, old_id TEXT NOT NULL, target TEXT NOT NULL, PRIMARY KEY(source,old_id));
