-- name: timeline
-- First page uses beforeDate=NULL. Next page uses the last returned row.
SELECT id,diary_date,minute,title,substr(body,1,96) AS preview,mood,favorite,
 (SELECT sha256 FROM document_image WHERE document_id=d.id AND position=0) AS thumb
FROM document AS d
WHERE kind='ENTRY' AND deleted_ms IS NULL
 AND (:beforeDate IS NULL OR diary_date<:beforeDate
 OR (diary_date=:beforeDate AND minute<:beforeMinute)
 OR (diary_date=:beforeDate AND minute=:beforeMinute AND id<:beforeId))
ORDER BY diary_date DESC,minute DESC,id DESC LIMIT 30;
-- name: month
SELECT diary_date,count(*) AS total FROM document
WHERE kind='ENTRY' AND deleted_ms IS NULL AND diary_date>=:lo AND diary_date<:hi
GROUP BY diary_date ORDER BY diary_date;
-- name: search
SELECT id,diary_date,minute,title,substr(ltrim(body, char(9,10,11,12,13,28,29,30,31,32,160,5760,8192,8193,
    8194,8195,8196,8197,8198,8199,8200,8201,8202,8232,8233,8239,8287,12288)),1,96) AS preview,mood,favorite,
 (SELECT sha256 FROM document_image WHERE document_id=d.id AND position=0) AS thumb
FROM document d
WHERE kind='ENTRY' AND deleted_ms IS NULL
 AND (:day IS NULL OR diary_date=:day)
 AND (:place IS NULL OR place=:place)
 AND (:onlyFav=0 OR favorite=1)
 AND (:tag IS NULL OR EXISTS(SELECT 1 FROM document_tag WHERE document_id=d.id AND tag=:tag))
 AND (:mood IS NULL OR mood=:mood)
 AND (:q='' OR instr(lower(title),lower(:q))>0 OR instr(lower(body),lower(:q))>0
 OR instr(lower(coalesce(place,'')),lower(:q))>0
 OR EXISTS(SELECT 1 FROM document_tag WHERE document_id=d.id AND instr(lower(tag),lower(:q))>0))
ORDER BY diary_date DESC,minute DESC,id DESC LIMIT 30 OFFSET :skip;
-- name: trash
UPDATE document SET deleted_ms=:now,updated_ms=:now,revision=revision+1
WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NULL AND revision=:rev
 AND NOT EXISTS(SELECT 1 FROM document WHERE draft_of=:id);
-- name: restore
UPDATE document SET deleted_ms=NULL,updated_ms=:now,revision=revision+1
WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NOT NULL AND revision=:rev;
-- name: trashVersions
SELECT id,revision FROM document WHERE kind='ENTRY' AND deleted_ms IS NOT NULL
 AND (:sourceId IS NULL OR id=:sourceId) ORDER BY id;
-- name: retainedBooks
SELECT b.id,b.title,count(*) AS copies,min(c.ordinal)+1 AS firstChapter
FROM book b JOIN document c ON c.book_id=b.id JOIN document e ON c.source_id=e.id
WHERE c.kind='CHAPTER' AND e.kind='ENTRY' AND e.deleted_ms IS NOT NULL
 AND (:sourceId IS NULL OR e.id=:sourceId)
GROUP BY b.id,b.title,b.created_ms ORDER BY b.created_ms DESC,b.id DESC;
-- name: purge
DELETE FROM document WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NOT NULL AND revision=:rev;
-- name: orphanAssets
SELECT sha256 FROM asset a WHERE NOT EXISTS
 (SELECT 1 FROM document_image i WHERE i.sha256=a.sha256);
-- name: chapter
INSERT INTO document(id,kind,diary_date,minute,zone_id,title,body,mood,place,favorite,
 created_ms,updated_ms,revision,book_id,ordinal,source_id)
SELECT :chapterId,'CHAPTER',diary_date,minute,zone_id,title,body,mood,place,0,
 :now,:now,1,:bookId,:ordinal,id FROM document
WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NULL AND revision=:rev;
-- name: copyTags
INSERT INTO document_tag(document_id,tag)
SELECT :chapterId,tag FROM document_tag WHERE document_id=:id;
-- name: copyImages
INSERT INTO document_image(document_id,position,sha256)
SELECT :chapterId,position,sha256 FROM document_image WHERE document_id=:id;
-- name: applyDraft
UPDATE document SET diary_date=:date, minute=:minute, zone_id=:zone, title=:title,
 body=:body,mood=:mood,place=:place,updated_ms=:now,revision=revision+1
WHERE id=:id AND kind='ENTRY' AND deleted_ms IS NULL AND revision=:rev;
