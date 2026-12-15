-- Run on an empty SQLite database. Room implements the same tables and indexes.
PRAGMA foreign_keys = ON;
BEGIN;
CREATE TABLE book (
  id TEXT NOT NULL PRIMARY KEY,
  title TEXT NOT NULL,
  cover TEXT NOT NULL,
  created_ms INTEGER NOT NULL
);
CREATE TABLE document (
  id TEXT NOT NULL PRIMARY KEY,
  kind TEXT NOT NULL,
  diary_date TEXT NOT NULL,
  minute INTEGER NOT NULL,
  zone_id TEXT NOT NULL,
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  mood TEXT,
  place TEXT,
  favorite INTEGER NOT NULL,
  created_ms INTEGER NOT NULL,
  updated_ms INTEGER NOT NULL,
  revision INTEGER NOT NULL,
  deleted_ms INTEGER,
  draft_of TEXT,
  base_revision INTEGER,
  book_id TEXT,
  ordinal INTEGER,
  source_id TEXT,
  FOREIGN KEY (draft_of) REFERENCES document(id) ON DELETE RESTRICT,
  FOREIGN KEY (book_id) REFERENCES book(id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uq_draft ON document(draft_of);
CREATE UNIQUE INDEX uq_chapter ON document(book_id,ordinal);
CREATE UNIQUE INDEX uq_source ON document(book_id,source_id);
CREATE INDEX ix_timeline ON document(kind,deleted_ms,diary_date,minute,id);
CREATE INDEX ix_favorites ON document(kind,deleted_ms,favorite,diary_date,minute,id);
CREATE INDEX ix_drafts ON document(kind,updated_ms);
CREATE TABLE document_tag (
  document_id TEXT NOT NULL,
  tag TEXT NOT NULL,
  PRIMARY KEY(document_id,tag),
  FOREIGN KEY (document_id) REFERENCES document(id) ON DELETE CASCADE
);
CREATE INDEX ix_tag ON document_tag(tag,document_id);
CREATE TABLE asset (
  sha256 TEXT NOT NULL PRIMARY KEY,
  mime TEXT NOT NULL,
  bytes INTEGER NOT NULL,
  width INTEGER NOT NULL,
  height INTEGER NOT NULL
);
CREATE TABLE document_image (
  document_id TEXT NOT NULL,
  position INTEGER NOT NULL,
  sha256 TEXT NOT NULL,
  PRIMARY KEY(document_id,position),
  FOREIGN KEY (document_id) REFERENCES document(id) ON DELETE CASCADE,
  FOREIGN KEY (sha256) REFERENCES asset(sha256) ON DELETE RESTRICT
);
CREATE INDEX ix_image_asset ON document_image(sha256);
CREATE UNIQUE INDEX uq_image ON document_image(document_id,sha256);
CREATE TABLE anchor (
  book_id TEXT NOT NULL,
  kind TEXT NOT NULL,
  ordinal INTEGER NOT NULL,
  block INTEGER NOT NULL,
  offset16 INTEGER NOT NULL,
  updated_ms INTEGER NOT NULL,
  PRIMARY KEY(book_id,kind),
  FOREIGN KEY (book_id,ordinal) REFERENCES document(book_id,ordinal) ON DELETE CASCADE
);
CREATE INDEX ix_anchor_chapter ON anchor(book_id,ordinal);
PRAGMA user_version = 1;
COMMIT;
