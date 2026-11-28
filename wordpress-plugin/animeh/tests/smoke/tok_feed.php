<?php
/**
 * Smoke tests for AnimehTok Phase C (C1 watch events, C2 ranker & controls, C3 watch history).
 *
 * Works both when required from `tests/smoke/run.php` and when executed
 * standalone (`PHPRC=/tmp/bin /tmp/bin/php tests/smoke/tok_feed.php`).
 *
 * Uses an in-memory SQLite database via `tests/sql/wpdb-sqlite.php` with tiny
 * MySQL-to-SQLite dialect translations (`INSERT IGNORE`, `ON DUPLICATE KEY UPDATE`,
 * `TIMESTAMPDIFF`, `GREATEST`) so every query, index, exclusion and batch count
 * executes against a real SQL engine.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

$__tok_feed_standalone = ! function_exists( 'step' );

if ( $__tok_feed_standalone ) {
	require_once __DIR__ . '/wordpress.php';
	$failures = 0;
	$passed   = 0;

	/**
	 * Run one check in standalone mode.
	 *
	 * @param string   $name Check description.
	 * @param callable $body Assertion body.
	 */
	function step( string $name, callable $body ): void {
		global $failures, $passed;

		try {
			$body();
			++$passed;
			echo "  ok   {$name}\n";
		} catch ( Throwable $e ) {
			++$failures;
			echo "  FAIL {$name}\n";
			echo '       ' . get_class( $e ) . ': ' . $e->getMessage() . "\n";
			echo '       ' . $e->getFile() . ':' . $e->getLine() . "\n";
		}
	}
}

require_once __DIR__ . '/../sql/wpdb-sqlite.php';

use Animeh\Plugin;
use Animeh\Rest\AuthController;
use Animeh\Rest\ShortsFeedController;
use Animeh\Storage\CatalogSchema;
use Animeh\Storage\ShortsFeedRanker;
use Animeh\Storage\ShortsFeedSchema;
use Animeh\Storage\ShortsRepository;
use Animeh\Storage\ShortsSchema;

echo "\nAnimehTok Faz C — İzleme Olayları, Sıralayıcı ve Geçmiş\n";

$__prev_wpdb       = $GLOBALS['wpdb'] ?? null;
$__prev_viewer     = $GLOBALS['__viewer'] ?? 0;
$__prev_transients = $GLOBALS['__transients'] ?? array();
$__prev_delta      = $GLOBALS['__delta'] ?? array();

/**
 * SQLite-backed wpdb translating the few MySQL-only clauses Phase C uses
 * (`INSERT IGNORE`, `ON DUPLICATE KEY UPDATE`, `TIMESTAMPDIFF`, `GREATEST`)
 * while counting every executed query accurately.
 */
$__feed_sql = new class() extends SqliteWpdb {

	private function translate_mysql( string $sql ): string {
		// INSERT IGNORE -> INSERT OR IGNORE
		$sql = (string) preg_replace( '/\bINSERT\s+IGNORE\s+INTO\b/i', 'INSERT OR IGNORE INTO', $sql );

		// GREATEST(a, b) -> MAX(a, b)
		$sql = (string) preg_replace( '/\bGREATEST\s*\(/i', 'MAX(', $sql );

		// TIMESTAMPDIFF(HOUR, col, 'datetime') -> ((julianday('datetime') - julianday(col)) * 24.0)
		$sql = (string) preg_replace(
			"/TIMESTAMPDIFF\s*\(\s*HOUR\s*,\s*([^,]+?)\s*,\s*('[^']*')\s*\)/i",
			'((julianday($2) - julianday($1)) * 24.0)',
			$sql
		);

		// ON DUPLICATE KEY UPDATE -> SQLite ON CONFLICT(...) DO UPDATE SET ...
		if ( preg_match( '/\bON\s+DUPLICATE\s+KEY\s+UPDATE\b/i', $sql ) ) {
			$conflict = '';
			if ( str_contains( $sql, 'animeh_short_watch' ) ) {
				$conflict = '(short_id, user_id, day)';
			} elseif ( str_contains( $sql, 'animeh_short_tag_affinity' ) ) {
				$conflict = '(user_id, tag_key)';
			}

			if ( '' !== $conflict ) {
				$parts  = preg_split( '/\bON\s+DUPLICATE\s+KEY\s+UPDATE\b/i', $sql, 2 );
				$before = $parts[0];
				$after  = $parts[1] ?? '';

				// Replace VALUES(col) with excluded.col
				$after = (string) preg_replace( '/\bVALUES\s*\(\s*(\w+)\s*\)/i', 'excluded.$1', $after );

				$sql = $before . " ON CONFLICT{$conflict} DO UPDATE SET " . $after;
			}
		}

		return $sql;
	}

	public function query( $sql ) {
		return parent::query( $this->translate_mysql( (string) $sql ) );
	}

	public function get_results( $sql, $out = null ): array {
		return parent::get_results( $this->translate_mysql( (string) $sql ), $out );
	}

	public function get_row( $sql, $out = null ) {
		return parent::get_row( $this->translate_mysql( (string) $sql ), $out );
	}

	public function get_var( $sql = null ) {
		return parent::get_var( $this->translate_mysql( (string) $sql ) );
	}
};

// Capture dbDelta statements from ShortsSchema + ShortsFeedSchema and build them in SQLite.
$GLOBALS['__delta']      = array();
$GLOBALS['__transients'] = array();
$GLOBALS['wpdb']         = new FakeWpdb();

ShortsSchema::install();
$__base_statements = $GLOBALS['__delta'];

$GLOBALS['__delta'] = array();
ShortsFeedSchema::install();
$__feed_statements = $GLOBALS['__delta'];

$GLOBALS['wpdb'] = $__feed_sql;

foreach ( array_merge( $__base_statements, $__feed_statements ) as $__stmt ) {
	$__feed_sql->create( $__stmt );
}

$__shorts_repo = new ShortsRepository();
$__ranker      = new ShortsFeedRanker( $__shorts_repo );
$__feed_ctrl   = new ShortsFeedController( $__ranker, $__shorts_repo );

/**
 * Helper to create a video row via ShortsRepository.
 *
 * @param array<string, mixed> $overrides Column overrides.
 */
$__make_video = static function ( array $overrides = array() ) use ( $__shorts_repo ): int {
	static $seq = 1;
	++$seq;
	$id = $__shorts_repo->create(
		array_merge(
			array(
				'user_id'     => 100 + ( $seq % 5 ),
				'slug'        => 'tok-feed-' . $seq,
				'description' => 'video ' . $seq,
				'storage_key' => 'animehtok/u/tok-feed-' . $seq . '.mp4',
				'thumb_key'   => 'animehtok/u/tok-feed-' . $seq . '.jpg',
				'sound_id'    => 0,
				'duration_ms' => 12000,
				'width'       => 720,
				'height'      => 1280,
				'published'   => true,
				'privacy'     => 'everyone',
			),
			$overrides
		)
	);
	if ( ! is_int( $id ) || $id <= 0 ) {
		throw new RuntimeException( 'video oluşturulamadı' );
	}
	return $id;
};

try {
	step(
		'ShortsFeedSchema dbDelta uyumlu, 4 tabloyu kuruyor ve drop() temizliyor',
		static function () use ( $__feed_statements, $__feed_sql ): void {
			if ( 4 !== count( $__feed_statements ) ) {
				throw new RuntimeException( '4 tablo beklenirdi, gelen: ' . count( $__feed_statements ) );
			}

			foreach ( $__feed_statements as $statement ) {
				if ( 1 === preg_match( '/^\s*--/m', $statement ) ) {
					throw new RuntimeException( 'SQL yorumu kaldı' );
				}
				if ( substr_count( rtrim( $statement, "; \n" ), ';' ) > 0 ) {
					throw new RuntimeException( 'ifade içinde noktalı virgül var' );
				}
				if ( 1 !== preg_match( '/CREATE TABLE\s+\S+\s*\((.*)\)[^)]*$/ms', $statement, $parts ) ) {
					throw new RuntimeException( 'CREATE TABLE ayrıştırılamadı' );
				}
				$declared = array_keys( CatalogSchema::columns_in( $parts[1] ) );
				$visible  = animeh_delta_columns( $statement );
				if ( array() !== array_diff( $declared, $visible ) ) {
					throw new RuntimeException( 'dbDelta tüm sütunları görmüyor' );
				}
			}

			$tables = $__feed_sql->get_col( "SELECT name FROM sqlite_master WHERE type = 'table'" );
			foreach ( ShortsFeedSchema::all() as $want ) {
				if ( ! in_array( $want, $tables, true ) ) {
					throw new RuntimeException( 'eksik Faz C tablosu: ' . $want );
				}
			}

			// Verify option set by install().
			if ( ShortsFeedSchema::VERSION !== get_option( ShortsFeedSchema::version_option() ) ) {
				throw new RuntimeException( 'şema sürüm seçeneği yazılmadı' );
			}
		}
	);

	step(
		'Faz C rotaları gerçek permission_callback ile kaydediliyor',
		static function () use ( $__feed_ctrl ): void {
			$GLOBALS['__routes']        = array();
			$GLOBALS['__route_options'] = array();

			$__feed_ctrl->register_routes();

			$expected = array(
				'/shorts/events',
				'/shorts/(?P<id>\d+)/not-interested',
				'/me/shorts/keyword-filters',
				'/me/shorts/feed/reset',
				'/me/shorts/history',
			);

			foreach ( $expected as $route ) {
				if ( ! array_key_exists( $route, $GLOBALS['__route_options'] ) ) {
					throw new RuntimeException( 'kayıtlı olmayan rota: ' . $route );
				}
			}

			// Authenticated endpoints must use AuthController::require_login.
			foreach ( array( '/shorts/(?P<id>\d+)/not-interested', '/me/shorts/feed/reset' ) as $auth_route ) {
				$opts = $GLOBALS['__route_options'][ $auth_route ];
				if ( array( AuthController::class, 'require_login' ) !== ( $opts['permission_callback'] ?? null ) ) {
					throw new RuntimeException( $auth_route . ' oturum izni kullanmıyor' );
				}
			}
		}
	);

	step(
		'events_batch_single_request',
		static function () use ( $__make_video, $__feed_ctrl, $__feed_sql ): void {
			// Create 50 videos (with tags on a subset).
			$video_ids = array();
			for ( $i = 0; $i < 50; $i++ ) {
				$tag         = $i % 2 === 0 ? '#aksiyon' : '#komedi';
				$video_ids[] = $__make_video(
					array(
						'user_id'     => 200 + ( $i % 10 ),
						'description' => "klip {$i} {$tag}",
					)
				);
			}

			// Build 50 events: 20 loops (+12), 15 completes (+8), 10 skips (-2), 5 partial (0).
			$events = array();
			foreach ( $video_ids as $idx => $vid ) {
				if ( $idx < 20 ) {
					$events[] = array( 'short_id' => $vid, 'watched_ms' => 24000, 'duration_ms' => 12000, 'loops' => 1 );
				} elseif ( $idx < 35 ) {
					$events[] = array( 'short_id' => $vid, 'watched_ms' => 11500, 'duration_ms' => 12000, 'loops' => 0 );
				} elseif ( $idx < 45 ) {
					$events[] = array( 'short_id' => $vid, 'watched_ms' => 900, 'duration_ms' => 12000, 'loops' => 0 );
				} else {
					$events[] = array( 'short_id' => $vid, 'watched_ms' => 5000, 'duration_ms' => 12000, 'loops' => 0 );
				}
			}

			$GLOBALS['__viewer'] = 301;
			$__feed_sql->queries = array();

			$res = $__feed_ctrl->events( new WP_REST_Request( array( 'events' => $events ) ) );
			if ( $res instanceof WP_Error ) {
				throw new RuntimeException( 'POST /shorts/events hata verdi: ' . $res->get_error_code() );
			}

			$query_count = count( $__feed_sql->queries );
			if ( $query_count > 3 ) {
				throw new RuntimeException( "50 olay için <= 3 sorgu beklenirdi, çalışan: {$query_count}" );
			}

			$data = $res->get_data();
			if ( true !== ( $data['ok'] ?? false ) || 50 !== (int) ( $data['accepted'] ?? 0 ) ) {
				throw new RuntimeException( 'beklenen {ok:true, accepted:50}, gelen: ' . wp_json_encode( $data ) );
			}

			// Verify watch rows persisted.
			$watch_count = (int) $__feed_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsFeedSchema::watch() . ' WHERE user_id = 301'
			);
			if ( 50 !== $watch_count ) {
				throw new RuntimeException( "50 watch satırı beklenirdi, bulunan: {$watch_count}" );
			}

			// Verify incremental rank_score values for each event type.
			$shorts = ShortsSchema::shorts();
			$r_loop = (float) $__feed_sql->get_var( "SELECT rank_score FROM {$shorts} WHERE id = {$video_ids[0]}" );
			$r_comp = (float) $__feed_sql->get_var( "SELECT rank_score FROM {$shorts} WHERE id = {$video_ids[20]}" );
			$r_skip = (float) $__feed_sql->get_var( "SELECT rank_score FROM {$shorts} WHERE id = {$video_ids[35]}" );
			$r_part = (float) $__feed_sql->get_var( "SELECT rank_score FROM {$shorts} WHERE id = {$video_ids[45]}" );

			if ( 12.0 !== $r_loop || 8.0 !== $r_comp || -2.0 !== $r_skip || 0.0 !== $r_part ) {
				throw new RuntimeException( "rank_score yanlış: loop={$r_loop} comp={$r_comp} skip={$r_skip} part={$r_part}" );
			}

			// Verify tag affinity populated.
			$aff_count = (int) $__feed_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsFeedSchema::tag_affinity() . ' WHERE user_id = 301'
			);
			if ( 2 !== $aff_count ) {
				throw new RuntimeException( "2 etiket ilgisi beklenirdi, bulunan: {$aff_count}" );
			}

			// Same-day duplicate upsert merges instead of adding a new row.
			$__feed_ctrl->events(
				new WP_REST_Request(
					array(
						'events' => array(
							array( 'short_id' => $video_ids[0], 'watched_ms' => 12000, 'duration_ms' => 12000, 'loops' => 1 ),
						),
					)
				)
			);
			$after_dup = (int) $__feed_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsFeedSchema::watch() . ' WHERE user_id = 301'
			);
			$merged_ms = (int) $__feed_sql->get_var(
				'SELECT watch_ms FROM ' . ShortsFeedSchema::watch() . " WHERE user_id = 301 AND short_id = {$video_ids[0]}"
			);
			if ( 50 !== $after_dup || 36000 !== $merged_ms ) {
				throw new RuntimeException( "aynı gün birleştirme hatalı: count={$after_dup}, watch_ms={$merged_ms}" );
			}

			// > 50 events rejected with 400 TOO_MANY_EVENTS.
			$too_many = array_fill( 0, 51, array( 'short_id' => $video_ids[0], 'watched_ms' => 3000, 'duration_ms' => 12000, 'loops' => 0 ) );
			$err      = $__feed_ctrl->events( new WP_REST_Request( array( 'events' => $too_many ) ) );
			if ( ! $err instanceof WP_Error || 'TOO_MANY_EVENTS' !== $err->get_error_code() || 400 !== (int) ( $err->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( '51 olayda 400 TOO_MANY_EVENTS beklenirdi' );
			}

			// Signed-out caller: only lightweight view_count bump, no watch rows.
			$GLOBALS['__viewer'] = 0;
			$before_views        = (int) $__feed_sql->get_var( "SELECT view_count FROM {$shorts} WHERE id = {$video_ids[49]}" );
			$__feed_sql->queries = array();
			$guest_res           = $__feed_ctrl->events(
				new WP_REST_Request(
					array(
						'events' => array(
							array( 'short_id' => $video_ids[49], 'watched_ms' => 12000, 'duration_ms' => 12000, 'loops' => 1 ),
						),
					)
				)
			);
			if ( $guest_res instanceof WP_Error || 1 !== count( $__feed_sql->queries ) ) {
				throw new RuntimeException( 'oturumsuz olay 1 hafif sorgu atmalı' );
			}
			$after_views = (int) $__feed_sql->get_var( "SELECT view_count FROM {$shorts} WHERE id = {$video_ids[49]}" );
			if ( $after_views !== $before_views + 1 ) {
				throw new RuntimeException( 'oturumsuz olay view_count artırmadı' );
			}
		}
	);

	step(
		'tag_affinity kullanıcı başına en iyi 30 ile sınırlı tutuluyor',
		static function () use ( $__make_video, $__ranker, $__feed_sql ): void {
			$events = array();
			for ( $i = 1; $i <= 35; $i++ ) {
				$vid      = $__make_video(
					array(
						'user_id'     => 250,
						'description' => "etiketli video #etiket{$i}",
					)
				);
				$events[] = array(
					'short_id'    => $vid,
					'watched_ms'  => $i <= 30 ? 24000 : 11500,
					'duration_ms' => 12000,
					'loops'       => $i <= 30 ? 1 : 0,
				);
			}

			$__ranker->record_events( 302, $events );

			$kept = (int) $__feed_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsFeedSchema::tag_affinity() . ' WHERE user_id = 302'
			);
			if ( 30 !== $kept ) {
				throw new RuntimeException( "en fazla 30 etiket ilgisi tutulmalı, bulunan: {$kept}" );
			}
		}
	);

	step(
		'180 günden eski izleme kayıtları budanıyor',
		static function () use ( $__make_video, $__ranker, $__feed_sql ): void {
			$vid = $__make_video( array( 'user_id' => 260 ) );

			$old_day    = gmdate( 'Y-m-d', time() - ( 200 * DAY_IN_SECONDS ) );
			$recent_day = gmdate( 'Y-m-d', time() - ( 10 * DAY_IN_SECONDS ) );

			$__ranker->record_events( 303, array( array( 'short_id' => $vid, 'watched_ms' => 6000, 'duration_ms' => 12000, 'loops' => 0 ) ), $old_day );
			$__ranker->record_events( 303, array( array( 'short_id' => $vid, 'watched_ms' => 6000, 'duration_ms' => 12000, 'loops' => 0 ) ), $recent_day );

			$removed = ShortsFeedRanker::prune_watch();
			if ( $removed < 1 ) {
				throw new RuntimeException( '200 günlük satır budanmadı' );
			}

			$remaining = (int) $__feed_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsFeedSchema::watch() . ' WHERE user_id = 303'
			);
			if ( 1 !== $remaining ) {
				throw new RuntimeException( "yalnız 10 günlük kayıt kalmalı, bulunan: {$remaining}" );
			}
		}
	);

	step(
		'filtre kelimesi geçen video akışta yok; önbellekli ikinci sayfa yeni sıralama sorgusu atmaz',
		static function () use ( $__make_video, $__feed_ctrl, $__ranker, $__feed_sql ): void {
			// Fresh isolated user 401.
			$GLOBALS['__viewer'] = 401;
			ShortsFeedRanker::invalidate( 401 );

			// Create 12 videos: 2 containing "spoiler", 10 clean, plus 1 private self video from another user.
			$spoiler_a = $__make_video( array( 'user_id' => 410, 'description' => 'Büyük SPOILER son sahne #anime' ) );
			$spoiler_b = $__make_video( array( 'user_id' => 411, 'description' => 'Normal açıklama', 'cover_text' => 'Dikkat spoiler var' ) );
			$private_v = $__make_video( array( 'user_id' => 412, 'description' => 'gizli video', 'privacy' => 'self' ) );

			for ( $i = 0; $i < 10; $i++ ) {
				$__make_video( array( 'user_id' => 420 + $i, 'description' => "temiz klip {$i} #anime" ) );
			}

			// Add keyword filter via REST controller.
			$added = $__feed_ctrl->add_keyword_filter( new WP_REST_Request( array( 'keyword' => 'Spoiler' ) ) );
			if ( $added instanceof WP_Error || 'spoiler' !== ( $added->get_data()['keyword'] ?? '' ) ) {
				throw new RuntimeException( 'anahtar kelime filtresi eklenemedi' );
			}
			$filter_id = (int) $added->get_data()['id'];

			// Page 1 (cache miss): must run exactly 1 ranking SQL query.
			$__feed_sql->queries = array();
			$page1               = $__ranker->page( 401, 0, 5 );

			if ( ! is_array( $page1 ) || 5 !== count( $page1 ) ) {
				throw new RuntimeException( 'ilk sayfa 5 video döndürmeli' );
			}
			if ( 1 !== count( $__feed_sql->queries ) ) {
				throw new RuntimeException( 'ilk sayfa tek sıralama sorgusu atmalı, atılan: ' . count( $__feed_sql->queries ) );
			}

			// Page 2 (cache hit): MUST execute 0 SQL queries!
			$__feed_sql->queries = array();
			$page2               = $__ranker->page( 401, 5, 5 );

			if ( ! is_array( $page2 ) || 5 !== count( $page2 ) ) {
				throw new RuntimeException( 'ikinci sayfa 5 video döndürmeli' );
			}
			if ( 0 !== count( $__feed_sql->queries ) ) {
				throw new RuntimeException( 'önbellekli ikinci sayfa yeni sorgu atmamalı, atılan: ' . count( $__feed_sql->queries ) );
			}

			// Verify spoiler videos and private video are completely absent across all cached items.
			$all_pages = $__ranker->page( 401, 0, 30 ) ?? array();
			$seen_ids  = array_map( static fn( array $r ): int => (int) $r['id'], $all_pages );

			if ( in_array( $spoiler_a, $seen_ids, true ) || in_array( $spoiler_b, $seen_ids, true ) ) {
				throw new RuntimeException( 'filtre kelimesi geçen video akışa sızdı' );
			}
			if ( in_array( $private_v, $seen_ids, true ) ) {
				throw new RuntimeException( 'gizli (self) video akışa sızdı' );
			}

			// Delete keyword filter by ?id= and confirm transient invalidated.
			$del = $__feed_ctrl->delete_keyword_filter( new WP_REST_Request( array( 'id' => $filter_id ) ) );
			if ( $del instanceof WP_Error || true !== ( $del->get_data()['ok'] ?? false ) ) {
				throw new RuntimeException( 'filtre id ile silinemedi' );
			}
			if ( false !== get_transient( ShortsFeedRanker::cache_key( 401 ) ) ) {
				throw new RuntimeException( 'filtre silinince transient temizlenmedi' );
			}

			// Delete by ?keyword= also works.
			$__feed_ctrl->add_keyword_filter( new WP_REST_Request( array( 'keyword' => 'korku' ) ) );
			$__feed_ctrl->delete_keyword_filter( new WP_REST_Request( array( 'keyword' => 'KORKU' ) ) );
			$list = $__feed_ctrl->list_keyword_filters()->get_data()['items'] ?? array();
			if ( array() !== $list ) {
				throw new RuntimeException( 'filtre keyword ile silinemedi' );
			}
		}
	);

	step(
		'not-interested -10 uygular, etiket ilgisini düşürür, transienti siler ve feed/reset temizler',
		static function () use ( $__make_video, $__feed_ctrl, $__ranker, $__feed_sql ): void {
			$GLOBALS['__viewer'] = 402;
			$target              = $__make_video( array( 'user_id' => 450, 'description' => 'sevmedim #korku #gerilim' ) );
			$shorts              = ShortsSchema::shorts();

			// Warm cache first.
			$__ranker->page( 402, 0, 5 );
			if ( false === get_transient( ShortsFeedRanker::cache_key( 402 ) ) ) {
				throw new RuntimeException( 'önbellek ısınmadı' );
			}

			$before_rank = (float) $__feed_sql->get_var( "SELECT rank_score FROM {$shorts} WHERE id = {$target}" );

			// Mark Not Interested twice — second call must be idempotent.
			$r1 = $__feed_ctrl->not_interested( new WP_REST_Request( array( 'id' => $target ) ) );
			$r2 = $__feed_ctrl->not_interested( new WP_REST_Request( array( 'id' => $target ) ) );
			if ( $r1 instanceof WP_Error || $r2 instanceof WP_Error ) {
				throw new RuntimeException( 'not-interested hata verdi' );
			}

			if ( false !== get_transient( ShortsFeedRanker::cache_key( 402 ) ) ) {
				throw new RuntimeException( 'not-interested transienti silmedi' );
			}

			$after_rank = (float) $__feed_sql->get_var( "SELECT rank_score FROM {$shorts} WHERE id = {$target}" );
			if ( $after_rank !== $before_rank - 10.0 ) {
				throw new RuntimeException( "rank_score -10 düşmeli (tek sefer), önce={$before_rank} sonra={$after_rank}" );
			}

			$korku_aff = (float) $__feed_sql->get_var(
				'SELECT score FROM ' . ShortsFeedSchema::tag_affinity() . " WHERE user_id = 402 AND tag_key = 'korku'"
			);
			if ( -10.0 !== $korku_aff ) {
				throw new RuntimeException( "etiket ilgisi -10 düşmedi: {$korku_aff}" );
			}

			// Marked video must not appear in subsequent feed pages.
			$ids = array_map( static fn( array $r ): int => (int) $r['id'], $__ranker->page( 402, 0, 30 ) ?? array() );
			if ( in_array( $target, $ids, true ) ) {
				throw new RuntimeException( 'ilgilenmiyorum denen video hâlâ akışta' );
			}

			// Add a keyword filter to verify feed/reset keeps keyword filters while wiping affinity + not_interested + transient.
			$__feed_ctrl->add_keyword_filter( new WP_REST_Request( array( 'keyword' => 'sakla' ) ) );
			$__ranker->page( 402, 0, 5 );

			$reset = $__feed_ctrl->reset_feed();
			if ( true !== ( $reset->get_data()['ok'] ?? false ) ) {
				throw new RuntimeException( 'feed/reset başarısız' );
			}
			if ( false !== get_transient( ShortsFeedRanker::cache_key( 402 ) ) ) {
				throw new RuntimeException( 'feed/reset transienti temizlemedi' );
			}

			$rem_aff = (int) $__feed_sql->get_var( 'SELECT COUNT(*) FROM ' . ShortsFeedSchema::tag_affinity() . ' WHERE user_id = 402' );
			$rem_ni  = (int) $__feed_sql->get_var( 'SELECT COUNT(*) FROM ' . ShortsFeedSchema::not_interested() . ' WHERE user_id = 402' );
			$rem_kw  = (int) $__feed_sql->get_var( 'SELECT COUNT(*) FROM ' . ShortsFeedSchema::keyword_filters() . ' WHERE user_id = 402' );

			if ( 0 !== $rem_aff || 0 !== $rem_ni || 1 !== $rem_kw ) {
				throw new RuntimeException( "reset sonrası durum yanlış: aff={$rem_aff} ni={$rem_ni} kw={$rem_kw}" );
			}
		}
	);

	step(
		'keyword_filters sınırları: 40 karakter ve en fazla 50 adet',
		static function () use ( $__feed_ctrl ): void {
			$GLOBALS['__viewer'] = 403;

			$too_long = $__feed_ctrl->add_keyword_filter( new WP_REST_Request( array( 'keyword' => str_repeat( 'ğ', 41 ) ) ) );
			if ( ! $too_long instanceof WP_Error || 'KEYWORD_TOO_LONG' !== $too_long->get_error_code() ) {
				throw new RuntimeException( '41 karakterlik filtre reddedilmedi' );
			}

			for ( $i = 1; $i <= 50; $i++ ) {
				$ok = $__feed_ctrl->add_keyword_filter( new WP_REST_Request( array( 'keyword' => "kelime{$i}" ) ) );
				if ( $ok instanceof WP_Error ) {
					throw new RuntimeException( "50 içindeki filtre eklenemedi ({$i}): " . $ok->get_error_code() );
				}
			}

			$fifty_first = $__feed_ctrl->add_keyword_filter( new WP_REST_Request( array( 'keyword' => 'kelime51' ) ) );
			if ( ! $fifty_first instanceof WP_Error || 'KEYWORD_LIMIT' !== $fifty_first->get_error_code() || 409 !== (int) ( $fifty_first->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( '51. filtre 409 KEYWORD_LIMIT dönmeli' );
			}
		}
	);

	step(
		'engellenen yaratıcı akışta görünmez ve aday yoksa page() null döner',
		static function () use ( $__make_video, $__shorts_repo, $__ranker, $__feed_sql ): void {
			$blocked_vid = $__make_video( array( 'user_id' => 480, 'description' => 'engellenecek video' ) );
			$__shorts_repo->block( 404, 480 );

			ShortsFeedRanker::invalidate( 404 );
			$rows = $__ranker->page( 404, 0, 30 ) ?? array();
			$ids  = array_map( static fn( array $r ): int => (int) $r['id'], $rows );

			if ( in_array( $blocked_vid, $ids, true ) ) {
				throw new RuntimeException( 'engellenen kullanıcının videosu akışta göründü' );
			}

			// Age all videos > 30 days on a dedicated check? Instead, test null fallback by deleting all rows in a fresh ranker check.
			// Actually test via a temporary clean window: move created_at back 60 days, verify null, then restore.
			$shorts = ShortsSchema::shorts();
			$__feed_sql->query( "UPDATE {$shorts} SET created_at = '2020-01-01 00:00:00'" );
			ShortsFeedRanker::invalidate( 404 );

			$fallback = $__ranker->page( 404, 0, 10 );
			if ( null !== $fallback ) {
				throw new RuntimeException( 'aday yokken ShortsFeedRanker::page() null dönmeli' );
			}

			// Restore recent timestamp so subsequent checks see live videos.
			$now = gmdate( 'Y-m-d H:i:s' );
			$__feed_sql->query( "UPDATE {$shorts} SET created_at = '{$now}'" );
		}
	);

	step(
		'C3 izleme geçmişi: en yeni gün önce, görünür videolar, ShortDto biçimi ve temizleme',
		static function () use ( $__make_video, $__ranker, $__feed_ctrl, $__feed_sql ): void {
			$v_old     = $__make_video( array( 'user_id' => 510, 'description' => 'eski gün videosu' ) );
			$v_new     = $__make_video( array( 'user_id' => 511, 'description' => 'yeni gün videosu' ) );
			$v_private = $__make_video( array( 'user_id' => 512, 'description' => 'gizli oldu', 'privacy' => 'self' ) );

			$day_old = gmdate( 'Y-m-d', time() - ( 5 * DAY_IN_SECONDS ) );
			$day_new = gmdate( 'Y-m-d' );

			$__ranker->record_events( 501, array( array( 'short_id' => $v_old, 'watched_ms' => 6000, 'duration_ms' => 12000, 'loops' => 0 ) ), $day_old );
			$__ranker->record_events( 501, array( array( 'short_id' => $v_private, 'watched_ms' => 6000, 'duration_ms' => 12000, 'loops' => 0 ) ), $day_new );
			$__ranker->record_events( 501, array( array( 'short_id' => $v_new, 'watched_ms' => 9000, 'duration_ms' => 12000, 'loops' => 0 ) ), $day_new );

			// Another user's history must remain untouched on DELETE.
			$__ranker->record_events( 502, array( array( 'short_id' => $v_old, 'watched_ms' => 6000, 'duration_ms' => 12000, 'loops' => 0 ) ), $day_new );

			$GLOBALS['__viewer'] = 501;

			// Page of 1 to verify has_more=true and newest-first ordering.
			$p1 = $__feed_ctrl->history( new WP_REST_Request( array( 'offset' => 0, 'per_page' => 1 ) ) )->get_data();
			if ( true !== ( $p1['has_more'] ?? false ) || 1 !== count( $p1['items'] ?? array() ) ) {
				throw new RuntimeException( 'history sayfalama/has_more hatalı' );
			}
			if ( $v_new !== (int) $p1['items'][0]['id'] ) {
				throw new RuntimeException( 'en yeni gün videosu ilk sırada değil' );
			}
			// Verify ShortDto shape keys from ShortsController::payloads().
			foreach ( array( 'id', 'slug', 'description', 'creator', 'view_count', 'like_count' ) as $key ) {
				if ( ! array_key_exists( $key, $p1['items'][0] ) ) {
					throw new RuntimeException( 'ShortDto eksik alan: ' . $key );
				}
			}

			// Full page: private video must be excluded; order must be [v_new, v_old].
			$full = $__feed_ctrl->history( new WP_REST_Request( array( 'offset' => 0, 'per_page' => 21 ) ) )->get_data();
			$ids  = array_map( static fn( array $x ): int => (int) $x['id'], $full['items'] ?? array() );
			if ( array( $v_new, $v_old ) !== $ids || false !== ( $full['has_more'] ?? true ) ) {
				throw new RuntimeException( 'history sırası veya gizlilik süzgeci hatalı: ' . implode( ',', $ids ) );
			}

			// Clear viewer 501 history.
			$cleared = $__feed_ctrl->clear_history()->get_data();
			if ( true !== ( $cleared['ok'] ?? false ) ) {
				throw new RuntimeException( 'DELETE /me/shorts/history ok:true dönmedi' );
			}
			$after = $__feed_ctrl->history( new WP_REST_Request( array( 'offset' => 0, 'per_page' => 21 ) ) )->get_data();
			if ( array() !== ( $after['items'] ?? null ) ) {
				throw new RuntimeException( 'geçmiş temizlenmedi' );
			}

			// Viewer 502 history untouched.
			$other_cnt = (int) $__feed_sql->get_var( 'SELECT COUNT(*) FROM ' . ShortsFeedSchema::watch() . ' WHERE user_id = 502' );
			if ( 1 !== $other_cnt ) {
				throw new RuntimeException( 'başka kullanıcının geçmişi etkilendi' );
			}
		}
	);

	step(
		'Faz C dış HTTP yapmıyor ve yasak tablolara dokunmuyor',
		static function () use ( $__feed_sql ): void {
			if ( array() !== animeh_http_log() ) {
				throw new RuntimeException( 'REST isteği içinde dış HTTP yapıldı: ' . implode( ', ', animeh_http_log() ) );
			}

			$forbidden = array( 'animeh_history', 'animeh_points', 'animeh_user_lists' );
			foreach ( $__feed_sql->queries as $sql ) {
				foreach ( $forbidden as $table ) {
					if ( str_contains( (string) $sql, $table ) ) {
						throw new RuntimeException( 'yasak tabloya dokunuldu: ' . $table . "\n" . $sql );
					}
				}
			}
		}
	);

	step(
		'ShortsFeedSchema::drop() tüm Faz C tablolarını ve sürüm seçeneğini siliyor',
		static function () use ( $__feed_sql ): void {
			ShortsFeedSchema::drop();

			$tables = $__feed_sql->get_col( "SELECT name FROM sqlite_master WHERE type = 'table'" );
			foreach ( ShortsFeedSchema::all() as $dropped ) {
				if ( in_array( $dropped, $tables, true ) ) {
					throw new RuntimeException( 'silinmeyen tablo: ' . $dropped );
				}
			}
			if ( false !== get_option( ShortsFeedSchema::version_option(), false ) ) {
				throw new RuntimeException( 'sürüm seçeneği silinmedi' );
			}
		}
	);
} finally {
	$GLOBALS['wpdb']         = $__prev_wpdb;
	$GLOBALS['__viewer']     = $__prev_viewer;
	$GLOBALS['__transients'] = $__prev_transients;
	$GLOBALS['__delta']      = $__prev_delta;
}

if ( $__tok_feed_standalone ) {
	echo "\n" . $passed . '/' . ( $passed + $failures ) . " kontrol geçti\n";
	exit( $failures > 0 ? 1 : 0 );
}
