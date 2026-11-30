<?php
/**
 * Reads and writes the catalog.
 *
 * Everything that touches `$wpdb` for works, seasons, episodes and sources
 * lives here, so the controllers stay about HTTP and the SQL stays in one file
 * where its indexes can be reasoned about.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use Animeh\Support\Similarity;
use Animeh\Support\StorageKey;
use WP_Error;

/**
 * Catalog persistence.
 */
final class CatalogRepository {

	/**
	 * Largest page an endpoint will return.
	 *
	 * A cap rather than a suggestion: without one, `per_page=100000` is a free
	 * denial of service against the database.
	 */
	public const MAX_PER_PAGE = 50;

	/**
	 * Insert or update a work.
	 *
	 * @param array<string, mixed> $data Column values.
	 * @param int                  $id   Existing id, or 0 to insert.
	 * @return int|WP_Error The work id.
	 */
	public function save_work( array $data, int $id = 0 ) {
		global $wpdb;

		$now = current_time( 'mysql', true );

		if ( $id > 0 ) {
			// Only what was actually sent. Filling the rest in from defaults —
			// which is what an insert needs — turns every partial update into
			// a wipe of everything the caller did not mention.
			$row = $this->work_changes( $data );

			$slug = $this->slug_for_update( $row, $id );

			if ( null === $slug ) {
				unset( $row['slug'] );
			} else {
				$row['slug'] = $slug;
			}

			$row['updated_at'] = $now;

			$updated = $wpdb->update( CatalogSchema::works(), $row, array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			if ( false === $updated ) {
				return $this->db_error( 'animeh_work_update_failed' );
			}

			return $id;
		}

		$row = $this->work_defaults( $data );

		$seed        = '' === (string) $row['slug'] ? (string) $row['title'] : (string) $row['slug'];
		$row['slug'] = $this->unique_slug( StorageKey::slug( $seed, $id ), $id );

		$row['updated_at'] = $now;
		$row['created_at'] = $now;

		$inserted = $wpdb->insert( CatalogSchema::works(), $row ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		if ( false === $inserted ) {
			return $this->db_error( 'animeh_work_insert_failed' );
		}

		return (int) $wpdb->insert_id;
	}

	/**
	 * The slug an update should write, or null to leave it alone.
	 *
	 * A slug is an address. It is regenerated only when the payload actually
	 * carries one, or carries an empty one alongside a title to derive it
	 * from; a partial update that never mentions the slug leaves the work
	 * where it was, which is what anyone linking to it expects.
	 *
	 * @param array<string, mixed> $row Provided columns.
	 * @param int                  $id  Work id.
	 */
	private function slug_for_update( array $row, int $id ): ?string {
		if ( ! array_key_exists( 'slug', $row ) ) {
			return null;
		}

		$seed = (string) $row['slug'];
		if ( '' === $seed ) {
			$seed = (string) ( $row['title'] ?? '' );
		}

		return '' === $seed ? null : $this->unique_slug( StorageKey::slug( $seed, $id ), $id );
	}

	/**
	 * One work by id.
	 *
	 * @param int $id Work id.
	 * @return array<string, mixed>|null
	 */
	public function work( int $id ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::works() . ' WHERE id = %d', $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * One work by slug, which is what a deep link carries.
	 *
	 * @param string $slug Work slug.
	 * @return array<string, mixed>|null
	 */
	public function work_by_slug( string $slug ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::works() . ' WHERE slug = %s', $slug ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * A work previously imported from Tenrai, so an import updates in place.
	 *
	 * @param int $tenrai_id Upstream id.
	 * @return array<string, mixed>|null
	 */
	public function work_by_tenrai_id( int $tenrai_id ): ?array {
		global $wpdb;

		if ( $tenrai_id <= 0 ) {
			return null;
		}

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::works() . ' WHERE tenrai_id = %d', $tenrai_id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * One work by the TMDB show it was imported from.
	 *
	 * The counterpart of the above, and it exists for the same reason:
	 * re-importing a title has to update the row rather than add a second one.
	 *
	 * @param int $tmdb_id TMDB TV id.
	 * @return array<string, mixed>|null
	 */
	public function work_by_tmdb_id( int $tmdb_id ): ?array {
		global $wpdb;

		if ( $tmdb_id <= 0 ) {
			return null;
		}

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::works() . ' WHERE tmdb_id = %d', $tmdb_id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * The work filled from one MangaBaka series.
	 *
	 * @param int $mangabaka_id MangaBaka series id.
	 * @return array<string, mixed>|null
	 */
	public function work_by_mangabaka_id( int $mangabaka_id ): ?array {
		global $wpdb;

		if ( $mangabaka_id <= 0 ) {
			return null;
		}

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::works() . ' WHERE mangabaka_id = %d LIMIT 1', $mangabaka_id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * The work imported from one MyAnimeList entry, on one shelf.
	 *
	 * The shelf is part of the question because MyAnimeList numbers anime
	 * and manga separately: anime 1 and manga 1 are different titles.
	 *
	 * @param int    $mal_id MyAnimeList id.
	 * @param string $kind   Work kind.
	 * @return array<string, mixed>|null
	 */
	public function work_by_mal_id( int $mal_id, string $kind ): ?array {
		global $wpdb;

		if ( $mal_id <= 0 ) {
			return null;
		}

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::works() . ' WHERE mal_id = %d AND kind = %s LIMIT 1', $mal_id, $kind ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * A page of works.
	 *
	 * @param array<string, mixed> $args search, kind, genre, format, year, season, status, sort, page, per_page, include_unpublished.
	 * @return array{items: array<int, array<string, mixed>>, total: int}
	 */
	/**
	 * How many of a title's genres are used to find neighbours.
	 *
	 * Eight. Past that the OR matches most of the catalogue and every result
	 * shares exactly one genre, which is the same as no ranking at all.
	 */
	private const SIMILAR_GENRES = 8;

	/**
	 * How many candidates are ranked, before the best are returned.
	 *
	 * Eighty, best-scored first. Large enough that a title sharing four
	 * genres is in the pool, small enough that the ranking is free.
	 */
	private const SIMILAR_POOL = 80;

	public function works( array $args = array() ): array {
		global $wpdb;

		$where  = array( 'kind = %s' );
		$params = array( (string) ( $args['kind'] ?? CatalogSchema::KIND_ANIME ) );

		// Unpublished rows are invisible unless an admin endpoint asks for
		// them, so a half-imported title never reaches the app.
		if ( empty( $args['include_unpublished'] ) ) {
			$where[] = 'published = 1';
		}

		$search = trim( (string) ( $args['search'] ?? '' ) );
		if ( '' !== $search ) {
			$like     = '%' . $wpdb->esc_like( $search ) . '%';
			$where[]  = '(title LIKE %s OR title_english LIKE %s OR title_japanese LIKE %s OR synonyms LIKE %s)';
			$params[] = $like;
			$params[] = $like;
			$params[] = $like;
			$params[] = $like;
		}

		$genre = trim( (string) ( $args['genre'] ?? '' ) );
		if ( '' !== $genre ) {
			// genres is a JSON array of names; the quoted match keeps "Action"
			// from also matching "Action Adventure". Both the plain and the
			// \u-escaped spelling, because wp_json_encode stores "Tek kadın"
			// as "Tek kad\u0131n" (see GenreMatch).
			$where[] = $this->genre_clause( $genre, $params );
		}

		// TV, Movie, OVA, ONA, Special — and on the other shelf Manga, Manhwa,
		// Doujinshi. Whatever the import wrote, matched exactly.
		$format = trim( (string) ( $args['format'] ?? '' ) );
		if ( '' !== $format ) {
			$where[]  = 'format = %s';
			$params[] = $format;
		}

		$year = (int) ( $args['year'] ?? 0 );
		if ( $year > 0 ) {
			$where[]  = 'year = %d';
			$params[] = $year;
		}

		$season = trim( (string) ( $args['season'] ?? '' ) );
		if ( '' !== $season ) {
			$where[]  = 'season = %s';
			$params[] = $season;
		}

		$status = trim( (string) ( $args['status'] ?? '' ) );
		if ( '' !== $status ) {
			$where[]  = 'status = %s';
			$params[] = $status;
		}

		$min_score = (float) ( $args['min_score'] ?? 0 );
		if ( $min_score > 0 ) {
			$where[]  = 'score >= %f';
			$params[] = $min_score;
		}

		$clause   = 'WHERE ' . implode( ' AND ', $where );
		$order    = $this->work_order( (string) ( $args['sort'] ?? 'recent' ) );
		$per_page = $this->per_page( $args );
		$page     = max( 1, (int) ( $args['page'] ?? 1 ) );
		$offset   = ( $page - 1 ) * $per_page;

		$table = CatalogSchema::works();

		// Two statements rather than SQL_CALC_FOUND_ROWS, which MySQL 8
		// deprecated and which forces the optimiser to materialise the whole
		// result set to answer a count.
		$total = (int) $wpdb->get_var(
			$wpdb->prepare( "SELECT COUNT(*) FROM {$table} {$clause}", $params ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
		);

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT * FROM {$table} {$clause} ORDER BY {$order} LIMIT %d OFFSET %d",
				array_merge( $params, array( $per_page, $offset ) )
			),
			ARRAY_A
		);

		return array(
			'items' => is_array( $rows ) ? $rows : array(),
			'total' => $total,
		);
	}

	/**
	 * Other titles somebody who liked this one might want.
	 *
	 * Ranked by how many genres they share, which is the whole idea: a title
	 * with three genres in common is a better suggestion than one with a
	 * single genre in common, and "same first genre" — which is what a plain
	 * `genre=` query gives — cannot tell those apart at all.
	 *
	 * The counting happens in PHP rather than in SQL because `genres` is a
	 * JSON array in a column rather than a join table. So the query's job is
	 * to produce a *candidate pool* cheaply — anything sharing at least one
	 * genre, best-scored first — and the ranking happens over that pool. One
	 * query either way, and the pool is bounded.
	 *
	 * Same shelf only: an anime page suggests anime. Crossing to manga would
	 * be a different feature and a surprise in a row that looks like the ones
	 * above it.
	 *
	 * @param array<string, mixed> $work  The row to find neighbours for.
	 * @param int                  $limit How many to return.
	 * @return array<int, array<string, mixed>> Work rows.
	 */
	public function similar( array $work, int $limit = 12 ): array {
		global $wpdb;

		$id     = (int) ( $work['id'] ?? 0 );
		$genres = json_decode( (string) ( $work['genres'] ?? '[]' ), true );
		$genres = is_array( $genres ) ? array_values( array_filter( array_map( 'strval', $genres ) ) ) : array();

		if ( $id <= 0 || array() === $genres ) {
			// Nothing to be similar *to*. An empty row is the honest answer
			// and the app draws no section at all rather than a shelf of
			// whatever happened to be popular.
			return array();
		}

		// Capped: a title tagged with fifteen genres would otherwise build a
		// fifteen-branch OR that matches most of the catalogue, which is both
		// slow and useless — everything would share one genre with it.
		$matched = array_slice( $genres, 0, self::SIMILAR_GENRES );

		$likes  = array();
		$params = array( (string) ( $work['kind'] ?? CatalogSchema::KIND_ANIME ), $id );

		foreach ( $matched as $genre ) {
			// Quoted, so "Action" does not also match "Action Adventure";
			// both spellings, as in works().
			$likes[] = $this->genre_clause( (string) $genre, $params );
		}

		$table = CatalogSchema::works();
		$order = $this->work_order( 'score' );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT * FROM {$table}
				 WHERE kind = %s AND published = 1 AND id <> %d AND (" . implode( ' OR ', $likes ) . ")
				 ORDER BY {$order} LIMIT %d",
				array_merge( $params, array( self::SIMILAR_POOL ) )
			),
			ARRAY_A
		);

		if ( ! is_array( $rows ) ) {
			return array();
		}

		// The rows arrive in score order; the ranking is a separate question
		// and lives in its own class, where it can be tested without a
		// database. See {@see Similarity}.
		return Similarity::rank( $genres, $rows, max( 1, $limit ) );
	}

	/**
	 * Delete a work and everything hanging off it.
	 *
	 * @param int $id Work id.
	 */
	public function delete_work( int $id ): bool {
		global $wpdb;

		$episodes = CatalogSchema::episodes();
		$sources  = CatalogSchema::sources();

		// Sources first: after the episodes are gone their ids cannot be found.
		$wpdb->query( $wpdb->prepare( "DELETE FROM {$sources} WHERE work_id = %d", $id ) ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
		$wpdb->query( $wpdb->prepare( "DELETE FROM {$episodes} WHERE work_id = %d", $id ) ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
		$wpdb->delete( CatalogSchema::seasons(), array( 'work_id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		$wpdb->delete( CatalogSchema::history(), array( 'work_id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		$wpdb->delete( CatalogSchema::library(), array( 'work_id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery

		return false !== $wpdb->delete( CatalogSchema::works(), array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * Insert or update an episode.
	 *
	 * @param int                  $work_id Owning work.
	 * @param array<string, mixed> $data    Column values.
	 * @param int                  $id      Existing id, or 0 to insert.
	 * @return int|WP_Error
	 */
	public function save_episode( int $work_id, array $data, int $id = 0 ) {
		global $wpdb;

		$now = current_time( 'mysql', true );

		if ( $id > 0 ) {
			// Only the columns the caller named. This is what publishing an
			// episode used to get wrong: the toggle sends four fields, the
			// rest were filled in from defaults, and the episode lost its
			// cover, its title, its synopsis and its duration on the way
			// through — the cover then falling back to the work's poster,
			// which is what it looked like from the outside.
			$row = $this->episode_changes( $data );

			$row['work_id']    = $work_id;
			$row['updated_at'] = $now;

			$updated = $wpdb->update( CatalogSchema::episodes(), $row, array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			if ( false === $updated ) {
				return $this->db_error( 'animeh_episode_update_failed' );
			}

			$this->ensure_season( $work_id, $this->season_of( $row, $id ) );

			return $id;
		}

		$row = $this->episode_defaults( $data );

		$row['work_id']    = $work_id;
		$row['updated_at'] = $now;

		// A re-import must not create a second row for the same episode; the
		// unique key would reject it, so the existing row is updated instead.
		// The original payload goes back in rather than the defaulted one, so
		// the update stays as partial as it was asked to be.
		$existing = $this->episode_by_number( $work_id, (int) $row['season_number'], (int) $row['number'] );
		if ( null !== $existing ) {
			return $this->save_episode( $work_id, $data, (int) $existing['id'] );
		}

		$row['created_at'] = $now;

		$inserted = $wpdb->insert( CatalogSchema::episodes(), $row ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		if ( false === $inserted ) {
			return $this->db_error( 'animeh_episode_insert_failed' );
		}

		// Read before ensure_season(): that may insert a season row, and
		// insert_id would then be the season's id, not the episode's.
		$id = (int) $wpdb->insert_id;

		$this->ensure_season( $work_id, (int) $row['season_number'] );

		return $id;
	}

	/**
	 * Which season a just-updated episode belongs to.
	 *
	 * Taken from the update when it named one, and read back otherwise: an
	 * update that never mentions the season still has to keep the season list
	 * honest.
	 *
	 * @param array<string, mixed> $row Provided columns.
	 * @param int                  $id  Episode id.
	 */
	private function season_of( array $row, int $id ): int {
		$season = (int) ( $row['season_number'] ?? 0 );

		if ( $season > 0 ) {
			return $season;
		}

		$existing = $this->episode( $id );

		return null === $existing ? 1 : max( 1, (int) $existing['season_number'] );
	}

	/**
	 * One episode by id.
	 *
	 * @param int $id Episode id.
	 * @return array<string, mixed>|null
	 */
	public function episode( int $id ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::episodes() . ' WHERE id = %d', $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * One episode by its position in the work.
	 *
	 * @param int $work_id Work id.
	 * @param int $season  Season number.
	 * @param int $number  Episode number.
	 * @return array<string, mixed>|null
	 */
	public function episode_by_number( int $work_id, int $season, int $number ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT * FROM ' . CatalogSchema::episodes() . ' WHERE work_id = %d AND season_number = %d AND number = %d',
				$work_id,
				$season,
				$number
			),
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * One episode by its exact number, decimals included.
	 *
	 * @param int   $work_id             Work id.
	 * @param float $number              Number, e.g. 10.5.
	 * @param int   $season              Season, or 0 for the earliest that has it.
	 * @param bool  $include_unpublished Whether drafts count.
	 * @return array<string, mixed>|null
	 */
	public function episode_at( int $work_id, float $number, int $season = 0, bool $include_unpublished = false ): ?array {
		global $wpdb;

		$table   = CatalogSchema::episodes();
		$works   = CatalogSchema::works();
		$sources = CatalogSchema::sources();

		// The number as the column stores it, DECIMAL(8,2), written out with
		// two places so "10.5" and "10.50" are the same lookup.
		$where  = array( 'e.work_id = %d', 'e.number = %s' );
		$params = array( $work_id, number_format( $number, 2, '.', '' ) );

		if ( $season > 0 ) {
			$where[]  = 'e.season_number = %d';
			$params[] = $season;
		}
		if ( ! $include_unpublished ) {
			$where[] = 'e.published = 1';
		}

		$clause = implode( ' AND ', $where );

		$row = $wpdb->get_row(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT e.*, w.poster_url AS work_poster, w.kind AS work_kind,
				        (SELECT COUNT(*) FROM {$sources} sv WHERE sv.episode_id = e.id AND sv.kind = 'video') AS video_sources,
				        (SELECT COUNT(*) FROM {$sources} ss WHERE ss.episode_id = e.id AND ss.kind = 'subtitle') AS subtitle_sources,
				        (SELECT COUNT(*) FROM {$sources} sp WHERE sp.episode_id = e.id AND sp.kind = 'page') AS page_count
				 FROM {$table} e
				 LEFT JOIN {$works} w ON w.id = e.work_id
				 WHERE {$clause}
				 ORDER BY e.season_number ASC
				 LIMIT 1",
				$params
			),
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Published works for a sitemap page, oldest first so pages stay stable.
	 *
	 * @param string $kind     anime/manga/novel, or '' for all.
	 * @param int    $page     1-based page.
	 * @param int    $per_page Rows per page.
	 * @return array{items: array<int, array<string, mixed>>, total: int}
	 */
	public function sitemap( string $kind, int $page, int $per_page ): array {
		global $wpdb;

		$table  = CatalogSchema::works();
		$where  = "published = 1 AND slug <> ''";
		$params = array();

		if ( '' !== $kind ) {
			$where   .= ' AND kind = %s';
			$params[] = $kind;
		}

		$count_sql = "SELECT COUNT(*) FROM {$table} WHERE {$where}";
		$total     = (int) $wpdb->get_var( array() === $params ? $count_sql : $wpdb->prepare( $count_sql, $params ) ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery

		$params[] = max( 1, $per_page );
		$params[] = ( max( 1, $page ) - 1 ) * max( 1, $per_page );

		$rows = $wpdb->get_results(
			$wpdb->prepare( "SELECT slug, kind, updated_at FROM {$table} WHERE {$where} ORDER BY id ASC LIMIT %d OFFSET %d", $params ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return array(
			'items' => is_array( $rows ) ? $rows : array(),
			'total' => $total,
		);
	}

	/**
	 * A WHERE fragment matching one genre in the JSON `genres` column.
	 *
	 * @param string            $genre  Genre name.
	 * @param array<int, mixed> $params Prepared-statement parameters, appended to.
	 */
	private function genre_clause( string $genre, array &$params ): string {
		global $wpdb;

		$parts = array();
		foreach ( \Animeh\Support\GenreMatch::needles( $genre ) as $needle ) {
			$parts[]  = 'genres LIKE %s';
			$params[] = '%' . $wpdb->esc_like( $needle ) . '%';
		}

		return '(' . implode( ' OR ', $parts ) . ')';
	}

	/**
	 * Episodes of a work, in broadcast order.
	 *
	 * @param int  $work_id             Work id.
	 * @param int  $season              Season, or 0 for every season.
	 * @param bool $include_unpublished Whether drafts are included.
	 * @return array<int, array<string, mixed>>
	 */
	public function episodes( int $work_id, int $season = 0, bool $include_unpublished = false ): array {
		global $wpdb;

		$where  = array( 'work_id = %d' );
		$params = array( $work_id );

		if ( $season > 0 ) {
			$where[]  = 'season_number = %d';
			$params[] = $season;
		}
		if ( ! $include_unpublished ) {
			$where[] = 'published = 1';
		}

		$table   = CatalogSchema::episodes();
		$works   = CatalogSchema::works();
		$sources = CatalogSchema::sources();
		$clause  = 'WHERE ' . implode( ' AND ', array_map( static fn( string $c ): string => 'e.' . $c, $where ) );

		// The work's poster comes along so an episode with no thumbnail of its
		// own still has something to draw. Most imports carry no per-episode
		// image, and a list of empty grey boxes is what that looked like.
		//
		// The source counts come along for a sharper reason: an imported
		// series has a row for every episode the metadata knows about, and
		// only some of them have a file behind them. Without the counts the
		// app cannot tell those apart, and "play the next episode" happily
		// picks one that cannot be played — which the player can only report
		// after asking for it. Both are indexed lookups on `episode_kind`.
		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT e.*, w.poster_url AS work_poster, w.kind AS work_kind,
				        (SELECT COUNT(*) FROM {$sources} sv WHERE sv.episode_id = e.id AND sv.kind = 'video') AS video_sources,
				        (SELECT COUNT(*) FROM {$sources} ss WHERE ss.episode_id = e.id AND ss.kind = 'subtitle') AS subtitle_sources,
				        -- Same reasoning as the two above: a chapter row on
				        -- its own cannot say whether it has anything to read.
				        (SELECT COUNT(*) FROM {$sources} sp WHERE sp.episode_id = e.id AND sp.kind = 'page') AS page_count
				 FROM {$table} e
				 LEFT JOIN {$works} w ON w.id = e.work_id
				 {$clause}
				 ORDER BY e.season_number ASC, e.number ASC",
				$params
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * The episode before or after this one, for the player's next/prev.
	 *
	 * Resolved in SQL rather than by loading the season: a 1000-episode series
	 * should not cost a thousand rows to answer "what is next".
	 *
	 * @param array<string, mixed> $episode   The current episode row.
	 * @param int                  $direction 1 for next, -1 for previous.
	 * @return array<string, mixed>|null
	 */
	public function adjacent_episode( array $episode, int $direction ): ?array {
		global $wpdb;

		$table   = CatalogSchema::episodes();
		$work_id = (int) $episode['work_id'];
		$season  = (int) $episode['season_number'];
		// The exact number, as text: chapter 10.5 cast to an integer is 10,
		// and "after 10" found 10.5 itself as its own next chapter.
		$number  = number_format( (float) $episode['number'], 2, '.', '' );

		// Ordering is (season, number), so "after" means a later number in this
		// season or any episode in a later season.
		if ( $direction >= 0 ) {
			$sql = "SELECT * FROM {$table}
				WHERE work_id = %d AND published = 1
				  AND (season_number > %d OR (season_number = %d AND number > %s))
				ORDER BY season_number ASC, number ASC LIMIT 1";
		} else {
			$sql = "SELECT * FROM {$table}
				WHERE work_id = %d AND published = 1
				  AND (season_number < %d OR (season_number = %d AND number < %s))
				ORDER BY season_number DESC, number DESC LIMIT 1";
		}

		$row = $wpdb->get_row(
			$wpdb->prepare( $sql, $work_id, $season, $season, $number ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Delete an episode and its sources.
	 *
	 * @param int $id Episode id.
	 */
	public function delete_episode( int $id ): bool {
		global $wpdb;

		$wpdb->delete( CatalogSchema::sources(), array( 'episode_id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		$wpdb->delete( CatalogSchema::history(), array( 'episode_id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery

		return false !== $wpdb->delete( CatalogSchema::episodes(), array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * Attach a media source to an episode.
	 *
	 * @param array<string, mixed> $data Column values.
	 * @param int                  $id   Existing id, or 0 to insert.
	 * @return int|WP_Error
	 */
	public function save_source( array $data, int $id = 0 ) {
		global $wpdb;

		$row = array(
			'episode_id'   => (int) ( $data['episode_id'] ?? 0 ),
			'work_id'      => (int) ( $data['work_id'] ?? 0 ),
			'kind'         => (string) ( $data['kind'] ?? 'video' ),
			'label'        => (string) ( $data['label'] ?? '' ),
			'language'     => (string) ( $data['language'] ?? '' ),
			'storage_key'  => (string) ( $data['storage_key'] ?? '' ),
			'external_url' => (string) ( $data['external_url'] ?? '' ),
			'mime'         => (string) ( $data['mime'] ?? '' ),
			'height'       => (int) ( $data['height'] ?? 0 ),
			'size_bytes'   => (int) ( $data['size_bytes'] ?? 0 ),
			'is_default'   => ! empty( $data['is_default'] ) ? 1 : 0,
			'sort_order'   => (int) ( $data['sort_order'] ?? 0 ),
		);

		if ( $id > 0 ) {
			$updated = $wpdb->update( CatalogSchema::sources(), $row, array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			if ( false === $updated ) {
				return $this->db_error( 'animeh_source_update_failed' );
			}
			$this->settle_default( $row, $id );
			return $id;
		}

		$row['created_at'] = current_time( 'mysql', true );

		$inserted = $wpdb->insert( CatalogSchema::sources(), $row ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		if ( false === $inserted ) {
			return $this->db_error( 'animeh_source_insert_failed' );
		}

		$new_id = (int) $wpdb->insert_id;
		$this->settle_default( $row, $new_id );

		return $new_id;
	}

	/**
	 * Sources attached to an episode.
	 *
	 * @param int    $episode_id Episode id.
	 * @param string $kind       video, subtitle or font; empty for all.
	 * @return array<int, array<string, mixed>>
	 */
	public function sources( int $episode_id, string $kind = '' ): array {
		global $wpdb;

		$table = CatalogSchema::sources();

		if ( '' === $kind ) {
			$sql    = "SELECT * FROM {$table} WHERE episode_id = %d ORDER BY kind ASC, sort_order ASC, height DESC";
			$params = array( $episode_id );
		} else {
			$sql    = "SELECT * FROM {$table} WHERE episode_id = %d AND kind = %s ORDER BY sort_order ASC, height DESC";
			$params = array( $episode_id, $kind );
		}

		$rows = $wpdb->get_results(
			$wpdb->prepare( $sql, $params ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Fonts registered against a work, shared by all its episodes.
	 *
	 * @param int $work_id Work id.
	 * @return array<int, array<string, mixed>>
	 */
	public function work_fonts( int $work_id ): array {
		global $wpdb;

		$table = CatalogSchema::sources();

		$rows = $wpdb->get_results(
			$wpdb->prepare( "SELECT * FROM {$table} WHERE work_id = %d AND kind = 'font' ORDER BY label ASC", $work_id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * One source by id.
	 *
	 * @param int $id Source id.
	 * @return array<string, mixed>|null
	 */
	public function source( int $id ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::sources() . ' WHERE id = %d', $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Remove a source.
	 *
	 * @param int $id Source id.
	 */
	public function delete_source( int $id ): bool {
		global $wpdb;
		return false !== $wpdb->delete( CatalogSchema::sources(), array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * Seasons of a work, with their episode counts.
	 *
	 * @param int $work_id Work id.
	 * @return array<int, array<string, mixed>>
	 */
	public function seasons( int $work_id ): array {
		global $wpdb;

		$seasons  = CatalogSchema::seasons();
		$episodes = CatalogSchema::episodes();

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.number, s.title,
					(SELECT COUNT(*) FROM {$episodes} e WHERE e.work_id = s.work_id AND e.season_number = s.number AND e.published = 1) AS episode_count
				 FROM {$seasons} s WHERE s.work_id = %d ORDER BY s.number ASC",
				$work_id
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Episodes published most recently, for the home screen's "new episodes".
	 *
	 * @param int $limit How many.
	 * @return array<int, array<string, mixed>>
	 */
	public function latest_episodes( int $limit = 20, string $kind = CatalogSchema::KIND_ANIME ): array {
		global $wpdb;

		$episodes = CatalogSchema::episodes();
		$works    = CatalogSchema::works();

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT e.*, w.kind AS work_kind, w.title AS work_title, w.slug AS work_slug, w.poster_url AS work_poster
				 FROM {$episodes} e
				 INNER JOIN {$works} w ON w.id = e.work_id
				 WHERE e.published = 1 AND w.published = 1 AND w.kind = %s
				 ORDER BY e.published_at DESC, e.id DESC
				 LIMIT %d",
				$kind,
				max( 1, min( $limit, self::MAX_PER_PAGE ) )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Every page of one chapter, in reading order.
	 *
	 * Pages are `sources` rows with `kind = 'page'`; a page of a manga stands
	 * in the same relation to a chapter as a video rendition does to an
	 * episode, and giving it a table of its own would have meant a second copy
	 * of everything that already reads that one.
	 *
	 * @param int $episode_id Chapter.
	 * @return array<int, array<string, mixed>>
	 */
	/**
	 * Remove every page of a chapter.
	 *
	 * The objects stay in the bucket. Clearing a chapter to re-upload it is
	 * routine and a delete is not undoable, so the rows go and the bytes wait
	 * for a deliberate cleanup.
	 *
	 * @param int $episode_id Chapter.
	 * @return int Rows removed.
	 */
	public function delete_pages( int $episode_id ): int {
		global $wpdb;

		$table = CatalogSchema::sources();

		return (int) $wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
				"DELETE FROM {$table} WHERE episode_id = %d AND kind = 'page'",
				$episode_id
			)
		);
	}

	public function pages( int $episode_id ): array {
		global $wpdb;

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT * FROM ' . CatalogSchema::sources() . " WHERE episode_id = %d AND kind = 'page' ORDER BY sort_order ASC, id ASC",
				$episode_id
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * How many pages each of a set of chapters has, in one query.
	 *
	 * @param int[] $episode_ids Chapters.
	 * @return array<int, int>
	 */
	public function page_counts( array $episode_ids ): array {
		global $wpdb;

		$ids = array_values( array_unique( array_filter( array_map( 'intval', $episode_ids ) ) ) );
		if ( array() === $ids ) {
			return array();
		}

		$placeholders = implode( ',', array_fill( 0, count( $ids ), '%d' ) );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT episode_id, COUNT(*) AS pages FROM ' . CatalogSchema::sources() .
				" WHERE kind = 'page' AND episode_id IN ({$placeholders}) GROUP BY episode_id",
				...$ids
			),
			ARRAY_A
		);

		$counts = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$counts[ (int) $row['episode_id'] ] = (int) $row['pages'];
		}

		return $counts;
	}

	/**
	 * Genres present in the catalog, with how many works carry each.
	 *
	 * Computed from the rows rather than kept in a table: the list is small,
	 * it changes on every import, and a stale genre filter is worse than a
	 * query.
	 *
	 * @return array<int, array{name: string, count: int}>
	 */
	public function genres( string $kind = CatalogSchema::KIND_ANIME ): array {
		global $wpdb;

		// One shelf at a time. Unfiltered this returned anime and manga genres
		// in one list, so the manga tab offered "Aksiyon", "Dram", "Shounen" —
		// names no manga carries — and every one of them returned nothing.
		$rows = $wpdb->get_col(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT genres FROM ' . CatalogSchema::works() . ' WHERE published = 1 AND kind = %s',
				$kind
			)
		);

		$counts = array();
		foreach ( is_array( $rows ) ? $rows : array() as $json ) {
			$names = json_decode( (string) $json, true );
			if ( ! is_array( $names ) ) {
				continue;
			}
			foreach ( $names as $name ) {
				if ( ! is_string( $name ) || '' === $name ) {
					continue;
				}
				$counts[ $name ] = ( $counts[ $name ] ?? 0 ) + 1;
			}
		}

		arsort( $counts );

		$out = array();
		foreach ( $counts as $name => $count ) {
			$out[] = array(
				'name'  => (string) $name,
				// What to send back as `genre=` on /catalog/works. The same
				// string today; a separate field so a display name can change
				// later without breaking the filter.
				'value' => (string) $name,
				'count' => (int) $count,
			);
		}

		return $out;
	}

	/**
	 * Row counts for the admin dashboard.
	 *
	 * @return array<string, int>
	 */
	public function counts(): array {
		global $wpdb;

		$count = static function ( string $table, string $clause = '' ) use ( $wpdb ): int {
			return (int) $wpdb->get_var( "SELECT COUNT(*) FROM {$table} {$clause}" ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
		};

		return array(
			'works'               => $count( CatalogSchema::works() ),
			'works_published'     => $count( CatalogSchema::works(), 'WHERE published = 1' ),
			'episodes'            => $count( CatalogSchema::episodes() ),
			'episodes_published'  => $count( CatalogSchema::episodes(), 'WHERE published = 1' ),
			'video_sources'       => $count( CatalogSchema::sources(), "WHERE kind = 'video'" ),
			'subtitle_sources'    => $count( CatalogSchema::sources(), "WHERE kind = 'subtitle'" ),
			'users'               => (int) $wpdb->get_var( "SELECT COUNT(*) FROM {$wpdb->users}" ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
		);
	}

	/**
	 * Make sure a season row exists for an episode's season number.
	 *
	 * @param int $work_id Work id.
	 * @param int $number  Season number.
	 */
	private function ensure_season( int $work_id, int $number ): void {
		global $wpdb;

		$number = max( 1, $number );

		$exists = $wpdb->get_var(
			$wpdb->prepare( 'SELECT id FROM ' . CatalogSchema::seasons() . ' WHERE work_id = %d AND number = %d', $work_id, $number ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		);

		if ( null !== $exists ) {
			return;
		}

		$wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			CatalogSchema::seasons(),
			array(
				'work_id'    => $work_id,
				'number'     => $number,
				'title'      => '',
				'created_at' => current_time( 'mysql', true ),
			)
		);
	}

	/**
	 * Keep at most one default per episode and kind.
	 *
	 * Two defaults means the player picks arbitrarily, which shows up later as
	 * "the subtitle language changes on its own".
	 *
	 * @param array<string, mixed> $row  The saved row.
	 * @param int                  $id   Its id.
	 */
	private function settle_default( array $row, int $id ): void {
		global $wpdb;

		if ( empty( $row['is_default'] ) ) {
			return;
		}

		$table = CatalogSchema::sources();

		$wpdb->query( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			$wpdb->prepare(
				"UPDATE {$table} SET is_default = 0 WHERE episode_id = %d AND kind = %s AND id <> %d",
				(int) $row['episode_id'],
				(string) $row['kind'],
				$id
			)
		);
	}

	/**
	 * A slug nobody else is using.
	 *
	 * @param string $slug    Desired slug.
	 * @param int    $exclude Work id to ignore, when updating.
	 */
	private function unique_slug( string $slug, int $exclude = 0 ): string {
		global $wpdb;

		$slug = '' === $slug ? 'anime' : $slug;
		$base = $slug;
		$table = CatalogSchema::works();

		for ( $suffix = 2; $suffix < 100; $suffix++ ) {
			$taken = $wpdb->get_var(
				$wpdb->prepare( "SELECT id FROM {$table} WHERE slug = %s AND id <> %d", $slug, $exclude ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			);

			if ( null === $taken ) {
				return $slug;
			}

			$slug = $base . '-' . $suffix;
		}

		// A hundred titles slugging the same way is not a naming collision any
		// more; fall back to something guaranteed unique.
		return $base . '-' . wp_generate_password( 6, false, false );
	}

	/**
	 * ORDER BY for a sort name, from a fixed list.
	 *
	 * Never interpolated from input: this is the one place a sort parameter
	 * could otherwise reach SQL.
	 *
	 * @param string $sort Requested sort.
	 */
	private function work_order( string $sort ): string {
		$works   = CatalogSchema::works();
		$reviews = CatalogSchema::reviews();

		// What readers scored a title, pulled towards a prior so that one
		// enthusiastic review cannot outrank a title fifty people liked. The
		// prior is five notional reviews at seven out of ten; a work with no
		// reviews therefore sits at exactly seven and is ordered by its
		// imported score, which is the honest answer until someone reviews it.
		$rated = "(SELECT (COALESCE(SUM(r.score), 0) + 35) / (COUNT(r.id) + 5)
			FROM {$reviews} r WHERE r.work_id = {$works}.id)";

		return match ( $sort ) {
			'score'       => 'score DESC, popularity ASC, id DESC',
			'popular'     => 'popularity ASC, score DESC, id DESC',
			'recommended' => "{$rated} DESC, score DESC, popularity ASC, id DESC",
			'title'       => 'title ASC, id ASC',
			'year'        => 'year DESC, title ASC',
			'oldest'      => 'created_at ASC, id ASC',
			default       => 'updated_at DESC, id DESC',
		};
	}

	/**
	 * A page size within the cap.
	 *
	 * @param array<string, mixed> $args Query arguments.
	 */
	private function per_page( array $args ): int {
		$requested = (int) ( $args['per_page'] ?? 20 );
		return max( 1, min( $requested, self::MAX_PER_PAGE ) );
	}

	/**
	 * The columns a work write may touch, and what a new row gets when the
	 * caller does not name one.
	 *
	 * The defaults belong to inserts alone. An update applies only the columns
	 * it was given — see [work_changes] — because a payload that says
	 * "publish this" is not a payload that says "and blank everything else".
	 *
	 * @return array<string, mixed>
	 */
	private function work_columns(): array {
		return array(
			'kind'             => CatalogSchema::KIND_ANIME,
			'tenrai_id'        => 0,
			'mal_id'           => 0,
			'mangabaka_id'     => 0,
			'tmdb_id'          => 0,
			'nh_id'            => 0,
			'slug'             => '',
			'title'            => '',
			'title_english'    => '',
			'title_japanese'   => '',
			'synonyms'         => '[]',
			'synopsis'         => '',
			'poster_url'       => '',
			'banner_url'       => '',
			'trailer_url'      => '',
			'score'            => 0,
			'popularity'       => 0,
			'year'             => 0,
			'season'           => '',
			'status'           => '',
			'format'           => '',
			'rating'           => '',
			'studio'           => '',
			'author'           => '',
			'genres'           => '[]',
			'total_episodes'   => 0,
			'duration_seconds' => 0,
			'published'        => 0,
			'adult'            => 0,
			'created_by'       => 0,
		);
	}

	/**
	 * A complete work row, for an insert.
	 *
	 * @param array<string, mixed> $data Provided values.
	 * @return array<string, mixed>
	 */
	private function work_defaults( array $data ): array {
		$row = array();

		foreach ( $this->work_columns() as $column => $default ) {
			$row[ $column ] = $data[ $column ] ?? $default;
		}

		return $row;
	}

	/**
	 * Just the columns a caller asked to change, for an update.
	 *
	 * @param array<string, mixed> $data Provided values.
	 * @return array<string, mixed>
	 */
	private function work_changes( array $data ): array {
		$row = array();

		foreach ( array_keys( $this->work_columns() ) as $column ) {
			if ( array_key_exists( $column, $data ) && null !== $data[ $column ] ) {
				$row[ $column ] = $data[ $column ];
			}
		}

		return $row;
	}

	/**
	 * The columns an episode write may touch, and what a new row gets when the
	 * caller does not name one.
	 *
	 * @return array<string, mixed>
	 */
	private function episode_columns(): array {
		return array(
			'season_number'    => 1,
			'number'           => 1,
			'title'            => '',
			'synopsis'         => '',
			'thumbnail_url'    => '',
			'duration_seconds' => 0,
			'intro_start'      => -1,
			'intro_end'        => -1,
			'outro_start'      => -1,
			'filler'           => 0,
			'published'        => 0,
			'published_at'     => '0000-00-00 00:00:00',
		);
	}

	/**
	 * A complete episode row, for an insert.
	 *
	 * @param array<string, mixed> $data Provided values.
	 * @return array<string, mixed>
	 */
	private function episode_defaults( array $data ): array {
		$row = array();

		foreach ( $this->episode_columns() as $column => $default ) {
			$row[ $column ] = $data[ $column ] ?? $default;
		}

		return $this->normalise_episode( $row );
	}

	/**
	 * Just the columns a caller asked to change, for an update.
	 *
	 * @param array<string, mixed> $data Provided values.
	 * @return array<string, mixed>
	 */
	private function episode_changes( array $data ): array {
		$row = array();

		foreach ( array_keys( $this->episode_columns() ) as $column ) {
			if ( array_key_exists( $column, $data ) && null !== $data[ $column ] ) {
				$row[ $column ] = $data[ $column ];
			}
		}

		return $this->normalise_episode( $row );
	}

	/**
	 * Keep the two numbers that address an episode inside their range.
	 *
	 * Applied to whichever of them is present, so it works for a whole row and
	 * for a two-column update alike.
	 *
	 * @param array<string, mixed> $row Columns about to be written.
	 * @return array<string, mixed>
	 */
	private function normalise_episode( array $row ): array {
		if ( isset( $row['season_number'] ) ) {
			$row['season_number'] = max( 1, (int) $row['season_number'] );
		}

		if ( isset( $row['number'] ) ) {
			$row['number'] = max( 0, (int) $row['number'] );
		}

		return $row;
	}

	/**
	 * Wrap the driver's message, which is the only clue when a write fails.
	 *
	 * @param string $code Error code.
	 */
	private function db_error( string $code ): WP_Error {
		global $wpdb;

		return new WP_Error(
			$code,
			'' !== (string) $wpdb->last_error ? (string) $wpdb->last_error : __( 'Veritabanı yazma hatası.', 'animeh' ),
			array( 'status' => 500 )
		);
	}
}
