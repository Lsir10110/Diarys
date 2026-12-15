-- Zero rows expected. These cross-row checks supplement domain validation and FKs.
SELECT 'kind' AS problem,id FROM document WHERE kind NOT IN ('DRAFT','ENTRY','CHAPTER')
UNION ALL SELECT 'shape',id FROM document WHERE
 (kind='CHAPTER' AND (book_id IS NULL OR ordinal IS NULL OR source_id IS NULL OR ordinal<0))
 OR (kind<>'CHAPTER' AND (book_id IS NOT NULL OR ordinal IS NOT NULL OR source_id IS NOT NULL))
 OR (kind<>'ENTRY' AND (deleted_ms IS NOT NULL OR favorite<>0))
 OR (kind<>'DRAFT' AND (draft_of IS NOT NULL OR base_revision IS NOT NULL))
 OR ((draft_of IS NULL)<>(base_revision IS NULL))
 OR (base_revision IS NOT NULL AND base_revision<1)
 OR favorite NOT IN (0,1) OR minute NOT BETWEEN 0 AND 1439 OR revision<1
UNION ALL SELECT 'draft_target',d.id FROM document d JOIN document e ON d.draft_of=e.id
 WHERE e.kind<>'ENTRY' OR e.deleted_ms IS NOT NULL
UNION ALL SELECT 'chapter_order',b.id FROM book b LEFT JOIN document d ON d.book_id=b.id
 GROUP BY b.id HAVING count(d.id) NOT BETWEEN 1 AND 365 OR min(ordinal)<>0 OR max(ordinal)<>count(d.id)-1
UNION ALL SELECT 'tag_count',document_id FROM document_tag GROUP BY document_id HAVING count(*)>10
UNION ALL SELECT 'image_order',document_id FROM document_image GROUP BY document_id
 HAVING min(position)<>0 OR max(position)<>count(*)-1 OR count(*)>9
UNION ALL SELECT 'anchor',a.book_id FROM anchor a JOIN document d ON d.book_id=a.book_id AND d.ordinal=a.ordinal
 WHERE a.kind NOT IN ('PROGRESS','BOOKMARK') OR a.offset16<0 OR a.block<0
 OR (a.block>0 AND (a.offset16<>0 OR NOT EXISTS
 (SELECT 1 FROM document_image WHERE document_id=d.id AND position=a.block-1)));
