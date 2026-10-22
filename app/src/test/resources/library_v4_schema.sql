CREATE TABLE IF NOT EXISTS `genre` (`id` TEXT NOT NULL, `name` TEXT, `song_count` INTEGER NOT NULL, `album_count` INTEGER NOT NULL, `seen_scan` INTEGER NOT NULL, PRIMARY KEY(`id`))
CREATE INDEX IF NOT EXISTS `index_genre_seen_scan` ON `genre` (`seen_scan`)
CREATE TABLE IF NOT EXISTS `artist` (`id` TEXT NOT NULL, `name` TEXT, `sort_name` TEXT, `album_count` INTEGER NOT NULL, `song_count` INTEGER NOT NULL, `cover_art` TEXT, `library_id` INTEGER, `seen_scan` INTEGER NOT NULL, PRIMARY KEY(`id`))
CREATE INDEX IF NOT EXISTS `index_artist_sort_name_id` ON `artist` (`sort_name`, `id`)
CREATE INDEX IF NOT EXISTS `index_artist_seen_scan` ON `artist` (`seen_scan`)
CREATE TABLE IF NOT EXISTS `album` (`id` TEXT NOT NULL, `name` TEXT, `sort_name` TEXT, `album_artist_id` TEXT, `album_artist` TEXT, `album_artist_sort` TEXT, `min_year` INTEGER NOT NULL, `max_year` INTEGER NOT NULL, `date` TEXT, `song_count` INTEGER NOT NULL, `duration` INTEGER NOT NULL, `release_type` TEXT, `compilation` INTEGER NOT NULL, `cover_art` TEXT, `imported_at` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `library_id` INTEGER, `genre` TEXT, `seen_scan` INTEGER NOT NULL, `rating` INTEGER NOT NULL, PRIMARY KEY(`id`))
CREATE INDEX IF NOT EXISTS `index_album_sort_name_id` ON `album` (`sort_name`, `id`)
CREATE INDEX IF NOT EXISTS `index_album_album_artist_sort_sort_name_id` ON `album` (`album_artist_sort`, `sort_name`, `id`)
CREATE INDEX IF NOT EXISTS `index_album_max_year_sort_name_id` ON `album` (`max_year`, `sort_name`, `id`)
CREATE INDEX IF NOT EXISTS `index_album_album_artist_id` ON `album` (`album_artist_id`)
CREATE INDEX IF NOT EXISTS `index_album_imported_at` ON `album` (`imported_at`)
CREATE INDEX IF NOT EXISTS `index_album_created_at_id` ON `album` (`created_at`, `id`)
CREATE INDEX IF NOT EXISTS `index_album_max_year_created_at_id` ON `album` (`max_year`, `created_at`, `id`)
CREATE INDEX IF NOT EXISTS `index_album_library_id` ON `album` (`library_id`)
CREATE INDEX IF NOT EXISTS `index_album_seen_scan` ON `album` (`seen_scan`)
CREATE TABLE IF NOT EXISTS `song` (`id` TEXT NOT NULL, `album_id` TEXT, `title` TEXT, `sort_title` TEXT, `artist` TEXT, `artist_id` TEXT, `album` TEXT, `album_artist_id` TEXT, `track` INTEGER NOT NULL, `disc` INTEGER NOT NULL, `year` INTEGER NOT NULL, `duration` INTEGER NOT NULL, `bit_rate` INTEGER NOT NULL, `sample_rate` INTEGER NOT NULL, `bit_depth` INTEGER NOT NULL, `channels` INTEGER NOT NULL, `suffix` TEXT, `content_type` TEXT, `size` INTEGER NOT NULL, `path` TEXT, `cover_art` TEXT, `rg_track_gain` REAL, `rg_track_peak` REAL, `rg_album_gain` REAL, `rg_album_peak` REAL, `genre` TEXT, `created_at` INTEGER NOT NULL, `library_id` INTEGER, `seen_scan` INTEGER NOT NULL, PRIMARY KEY(`id`))
CREATE INDEX IF NOT EXISTS `index_song_album_id` ON `song` (`album_id`)
CREATE INDEX IF NOT EXISTS `index_song_artist_id` ON `song` (`artist_id`)
CREATE INDEX IF NOT EXISTS `index_song_year` ON `song` (`year`)
CREATE INDEX IF NOT EXISTS `index_song_seen_scan` ON `song` (`seen_scan`)
CREATE TABLE IF NOT EXISTS `album_genre` (`album_id` TEXT NOT NULL, `genre_id` TEXT NOT NULL, PRIMARY KEY(`album_id`, `genre_id`), FOREIGN KEY(`album_id`) REFERENCES `album`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`genre_id`) REFERENCES `genre`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )
CREATE INDEX IF NOT EXISTS `index_album_genre_genre_id_album_id` ON `album_genre` (`genre_id`, `album_id`)
CREATE TABLE IF NOT EXISTS `song_genre` (`song_id` TEXT NOT NULL, `genre_id` TEXT NOT NULL, PRIMARY KEY(`song_id`, `genre_id`), FOREIGN KEY(`song_id`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`genre_id`) REFERENCES `genre`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )
CREATE INDEX IF NOT EXISTS `index_song_genre_genre_id_song_id` ON `song_genre` (`genre_id`, `song_id`)
CREATE TABLE IF NOT EXISTS `album_artist` (`album_id` TEXT NOT NULL, `artist_id` TEXT NOT NULL, PRIMARY KEY(`album_id`, `artist_id`), FOREIGN KEY(`album_id`) REFERENCES `album`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`artist_id`) REFERENCES `artist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )
CREATE INDEX IF NOT EXISTS `index_album_artist_artist_id_album_id` ON `album_artist` (`artist_id`, `album_id`)
CREATE TABLE IF NOT EXISTS `library` (`id` INTEGER NOT NULL, `name` TEXT, PRIMARY KEY(`id`))
CREATE TABLE IF NOT EXISTS `sync_state` (`id` INTEGER NOT NULL, `kind` TEXT, `scan_id` INTEGER NOT NULL, `stage` TEXT, `next_offset` INTEGER NOT NULL, `stage_first_total` INTEGER NOT NULL, `stage_last_total` INTEGER NOT NULL, `stage_received` INTEGER NOT NULL, `sweep_ok` TEXT NOT NULL, `scan_moved` INTEGER NOT NULL, `started_at` INTEGER NOT NULL, `finished_at` INTEGER NOT NULL, `last_scan_at_start` TEXT, `last_scan_seen` TEXT, `pending_watermark` INTEGER NOT NULL, `watermark` INTEGER NOT NULL, `ready_genres` INTEGER NOT NULL, `ready_artists` INTEGER NOT NULL, `ready_albums` INTEGER NOT NULL, `ready_songs` INTEGER NOT NULL, `result` TEXT, `failure_reason` TEXT, `error` TEXT, `full_scan_done` INTEGER NOT NULL, `last_success_kind` TEXT, `last_success_at` INTEGER NOT NULL, `last_success_last_scan` TEXT, `listening_mark` INTEGER NOT NULL, PRIMARY KEY(`id`))
CREATE VIRTUAL TABLE IF NOT EXISTS `song_fts` USING FTS4(`title` TEXT, tokenize=unicode61 `remove_diacritics=2`, content=`song`)
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_BEFORE_UPDATE BEFORE UPDATE ON `song` BEGIN DELETE FROM `song_fts` WHERE `docid`=OLD.`rowid`; END
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_BEFORE_DELETE BEFORE DELETE ON `song` BEGIN DELETE FROM `song_fts` WHERE `docid`=OLD.`rowid`; END
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_AFTER_UPDATE AFTER UPDATE ON `song` BEGIN INSERT INTO `song_fts`(`docid`, `title`) VALUES (NEW.`rowid`, NEW.`title`); END
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_AFTER_INSERT AFTER INSERT ON `song` BEGIN INSERT INTO `song_fts`(`docid`, `title`) VALUES (NEW.`rowid`, NEW.`title`); END
CREATE VIRTUAL TABLE IF NOT EXISTS `album_fts` USING FTS4(`name` TEXT, tokenize=unicode61 `remove_diacritics=2`, content=`album`)
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_album_fts_BEFORE_UPDATE BEFORE UPDATE ON `album` BEGIN DELETE FROM `album_fts` WHERE `docid`=OLD.`rowid`; END
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_album_fts_BEFORE_DELETE BEFORE DELETE ON `album` BEGIN DELETE FROM `album_fts` WHERE `docid`=OLD.`rowid`; END
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_album_fts_AFTER_UPDATE AFTER UPDATE ON `album` BEGIN INSERT INTO `album_fts`(`docid`, `name`) VALUES (NEW.`rowid`, NEW.`name`); END
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_album_fts_AFTER_INSERT AFTER INSERT ON `album` BEGIN INSERT INTO `album_fts`(`docid`, `name`) VALUES (NEW.`rowid`, NEW.`name`); END
CREATE VIRTUAL TABLE IF NOT EXISTS `artist_fts` USING FTS4(`name` TEXT, tokenize=unicode61 `remove_diacritics=2`, content=`artist`)
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_artist_fts_BEFORE_UPDATE BEFORE UPDATE ON `artist` BEGIN DELETE FROM `artist_fts` WHERE `docid`=OLD.`rowid`; END
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_artist_fts_BEFORE_DELETE BEFORE DELETE ON `artist` BEGIN DELETE FROM `artist_fts` WHERE `docid`=OLD.`rowid`; END
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_artist_fts_AFTER_UPDATE AFTER UPDATE ON `artist` BEGIN INSERT INTO `artist_fts`(`docid`, `name`) VALUES (NEW.`rowid`, NEW.`name`); END
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_artist_fts_AFTER_INSERT AFTER INSERT ON `artist` BEGIN INSERT INTO `artist_fts`(`docid`, `name`) VALUES (NEW.`rowid`, NEW.`name`); END
CREATE TABLE IF NOT EXISTS `song_facts` (`song_rowid` INTEGER NOT NULL, `bpm` INTEGER, `original_year` INTEGER NOT NULL, `compilation` INTEGER NOT NULL, `play_count` INTEGER NOT NULL, `play_date` INTEGER NOT NULL, `rating` INTEGER NOT NULL, `starred` INTEGER NOT NULL, `starred_at` INTEGER NOT NULL, PRIMARY KEY(`song_rowid`))
CREATE TABLE IF NOT EXISTS `song_value` (`kind` INTEGER NOT NULL, `value` TEXT NOT NULL, `song_rowid` INTEGER NOT NULL, PRIMARY KEY(`kind`, `value`, `song_rowid`))
CREATE INDEX IF NOT EXISTS `index_song_value_song_rowid` ON `song_value` (`song_rowid`)
CREATE TABLE IF NOT EXISTS `song_artist` (`role` INTEGER NOT NULL, `artist_id` TEXT NOT NULL, `name` TEXT NOT NULL, `song_rowid` INTEGER NOT NULL, PRIMARY KEY(`role`, `artist_id`, `song_rowid`))
CREATE INDEX IF NOT EXISTS `index_song_artist_song_rowid` ON `song_artist` (`song_rowid`)
CREATE INDEX IF NOT EXISTS `index_song_artist_role_name` ON `song_artist` (`role`, `name`)
CREATE TABLE IF NOT EXISTS `loved_artist` (`artist_id` TEXT NOT NULL, PRIMARY KEY(`artist_id`))
