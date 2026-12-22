-- 1 on the row that shows a card in "one per card" search when nothing narrows it to particular printings: its newest
-- printing with art (CatalogRepository's representative order). With it, a search on card fields alone (empty,
-- t:, o:, c:, f:, otag: ...) picks those rows directly instead of ranking all ~100k rows on every keystroke.
-- Kept by SearchIndex (VERSION 3).
ALTER TABLE card_search ADD COLUMN card_rank INTEGER;
