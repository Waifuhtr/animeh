<?php
/**
 * Novel chapters' text and the pictures inside it.
 *
 * The chapter itself is an ordinary `episodes` row, exactly as a manga
 * chapter is, so the library, history, "continue", points and standings all
 * work without knowing novels exist. What a novel adds is the text, in
 * `chapter_texts`, and its pictures, as `sources` rows of kind `image`.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use Animeh\Support\NovelText;

/**
 * Text and image rows for novel chapters.
 */
final class NovelRepository {

	/**
	 * The text row of a chapter.
	 *
	 * @param int $episode_id Chapter.
	 * @return array<string, mixed>|null
	 */
	public function text( int $episode_id ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::chapter_texts() . ' WHERE episode_id = %d', $episode_id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Word counts for a set of chapters, in one query.
	 *
	 * @param int[] $episode_ids Chapters.
	 * @return array<int, int> Chapter id to word count.
	 */
	public function word_counts( array $episode_ids ): array {
		global $wpdb;

		$ids = array_values( array_unique( array_filter( array_map( 'intval', $episode_ids ) ) ) );
		if ( array() === $ids ) {
			return array();
		}

		$placeholders = implode( ',', array_fill( 0, count( $ids ), '%d' ) );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT episode_id, word_count FROM ' . CatalogSchema::chapter_texts() . " WHERE episode_id IN ({$placeholders})",
				...$ids
			),
			ARRAY_A
		);

		$counts = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$counts[ (int) $row['episode_id'] ] = (int) $row['word_count'];
		}

		return $counts;
	}

	/**
	 * Store a chapter's text, and its reading time on the chapter.
	 *
	 * @param int    $episode_id Chapter.
	 * @param int    $work_id    Novel.
	 * @param string $body       Clean text.
	 * @param string $source     Where it came from: text, txt, epub, pdf.
	 * @return int Words.
	 */
	public function save_text( int $episode_id, int $work_id, string $body, string $source ): int {
		global $wpdb;

		$words   = NovelText::word_count( $body );
		$seconds = NovelText::reading_seconds( $words, count( NovelText::image_ids( $body ) ) );
		$now     = current_time( 'mysql', true );
		$table   = CatalogSchema::chapter_texts();

		$wpdb->query( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
				"INSERT INTO {$table} (episode_id, work_id, body, word_count, source, updated_at)
				 VALUES (%d, %d, %s, %d, %s, %s)
				 ON DUPLICATE KEY UPDATE body = VALUES(body), word_count = VALUES(word_count),
				   source = VALUES(source), work_id = VALUES(work_id), updated_at = VALUES(updated_at)",
				$episode_id,
				$work_id,
				$body,
				$words,
				$source,
				$now
			)
		);

		// The reading time is the chapter's length: what progress is a share
		// of and what completion is measured against. Written here so it can
		// never disagree with the text.
		$wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			CatalogSchema::episodes(),
			array( 'duration_seconds' => $seconds, 'updated_at' => $now ),
			array( 'id' => $episode_id )
		);

		return $words;
	}

	/**
	 * Remove a chapter's text and its picture rows.
	 *
	 * The bucket objects stay, as a deleted manga chapter's pages do.
	 *
	 * @param int $episode_id Chapter.
	 */
	public function delete( int $episode_id ): void {
		global $wpdb;

		$wpdb->delete( CatalogSchema::chapter_texts(), array( 'episode_id' => $episode_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		$wpdb->delete( CatalogSchema::sources(), array( 'episode_id' => $episode_id, 'kind' => 'image' ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * Picture rows by id, limited to one chapter's work.
	 *
	 * Limited to the work so a chapter's text cannot pull in a picture that
	 * belongs to some other title by naming its id.
	 *
	 * @param int[] $ids     Source ids.
	 * @param int   $work_id Novel.
	 * @return array<int, array<string, mixed>> Id to row.
	 */
	public function images( array $ids, int $work_id ): array {
		global $wpdb;

		$ids = array_values( array_unique( array_filter( array_map( 'intval', $ids ) ) ) );
		if ( array() === $ids ) {
			return array();
		}

		$placeholders = implode( ',', array_fill( 0, count( $ids ), '%d' ) );
		$params       = array_merge( $ids, array( $work_id ) );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT * FROM ' . CatalogSchema::sources() . " WHERE id IN ({$placeholders}) AND work_id = %d AND kind = 'image'",
				...$params
			),
			ARRAY_A
		);

		$images = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$images[ (int) $row['id'] ] = $row;
		}

		return $images;
	}
}
