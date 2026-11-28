<?php
/**
 * Smoke tests for AnimehTok B6 (reports & moderation) and B7 (profile library).
 *
 * Works both when required from `tests/smoke/run.php` and when executed
 * standalone (`PHPRC=/tmp/bin /tmp/bin/php tests/smoke/tok_library.php`).
 *
 * Uses an in-memory SQLite database via `tests/sql/wpdb-sqlite.php` so every
 * query, unique index, privacy clause and cascade delete runs for real, then
 * restores the host harness's `$GLOBALS['wpdb']`.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

$__tok_lib_standalone = ! function_exists( 'step' );

if ( $__tok_lib_standalone ) {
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

use Animeh\Rest\AuthController;
use Animeh\Rest\Permissions;
use Animeh\Rest\ShortsLibraryController;
use Animeh\Rest\ShortsReportsController;
use Animeh\Storage\ShortsRepository;
use Animeh\Storage\ShortsSchema;

echo "\nAnimehTok B6/B7 — Şikâyet ve Profil Kütüphanesi\n";

$__prev_wpdb   = $GLOBALS['wpdb'] ?? null;
$__prev_viewer = $GLOBALS['__viewer'] ?? 0;

// SQLite-backed wpdb that also translates MySQL `INSERT IGNORE` to SQLite's
// `INSERT OR IGNORE` so unique constraints behave identically to production.
$__tok_sql = new class() extends SqliteWpdb {
	public function query( $sql ) {
		$sql = preg_replace( '/\bINSERT\s+IGNORE\s+INTO\b/i', 'INSERT OR IGNORE INTO', (string) $sql );
		return parent::query( $sql );
	}
};

$GLOBALS['__delta'] = array();
$GLOBALS['wpdb']    = new FakeWpdb();
ShortsSchema::install();
$__tok_statements   = $GLOBALS['__delta'];
$GLOBALS['wpdb']    = $__tok_sql;

foreach ( $__tok_statements as $__stmt ) {
	$__tok_sql->create( $__stmt );
}

// In-memory user meta store injected into ShortsLibraryController.
$__tok_meta = array();
$__read_meta = static function ( int $user_id, string $key ) use ( &$__tok_meta ): string {
	return (string) ( $__tok_meta[ $user_id ][ $key ] ?? '' );
};

$__shorts_repo = new ShortsRepository();
$__lib_ctrl    = static fn() => new ShortsLibraryController( null, $__read_meta );
$__rep_ctrl    = static fn( bool $mod = false ) => new ShortsReportsController( null, static fn(): bool => $mod );

/**
 * Helper to create a video row directly through ShortsRepository.
 *
 * @param array<string, mixed> $overrides Column overrides.
 */
$__make_short = static function ( array $overrides = array() ) use ( $__shorts_repo ): int {
	static $seq = 1;
	++$seq;
	$id = $__shorts_repo->create(
		array_merge(
			array(
				'user_id'     => 10,
				'slug'        => 'tok-lib-' . $seq,
				'description' => 'video ' . $seq,
				'storage_key' => 'animehtok/u10/tok-lib-' . $seq . '.mp4',
				'thumb_key'   => 'animehtok/u10/tok-lib-' . $seq . '.jpg',
				'sound_id'    => 0,
				'duration_ms' => 10000,
				'width'       => 720,
				'height'      => 1280,
				'published'   => true,
				'privacy'     => 'public',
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
		'B6/B7 rotaları gerçek permission_callback ile kaydediliyor',
		static function () use ( $__lib_ctrl, $__rep_ctrl ): void {
			$GLOBALS['__routes']        = array();
			$GLOBALS['__route_options'] = array();

			$__lib_ctrl()->register_routes();
			$__rep_ctrl()->register_routes();

			$expected_routes = array(
				'/shorts/(?P<id>\d+)/report',
				'/shorts/comments/(?P<id>\d+)/report',
				'/admin/shorts/reports',
				'/admin/shorts/reports/(?P<id>\d+)/resolve',
				'/shorts/users/(?P<id>\d+)/videos',
				'/shorts/users/(?P<id>\d+)/liked',
				'/shorts/(?P<id>\d+)/pin',
				'/me/shorts/collections',
				'/me/shorts/collections/(?P<id>\d+)',
				'/me/shorts/collections/(?P<id>\d+)/items/(?P<short>\d+)',
				'/shorts/users/(?P<id>\d+)/collections',
				'/shorts/collections/(?P<id>\d+)',
				'/me/shorts/playlists',
				'/me/shorts/playlists/(?P<id>\d+)/items',
				'/me/shorts/playlists/(?P<id>\d+)/items/(?P<short>\d+)',
				'/shorts/playlists/(?P<id>\d+)',
				'/shorts/users/(?P<id>\d+)/view-profile',
				'/me/shorts/profile-views',
			);

			foreach ( $expected_routes as $route ) {
				if ( ! array_key_exists( $route, $GLOBALS['__route_options'] ) ) {
					throw new RuntimeException( 'kayıtlı olmayan rota: ' . $route );
				}
			}

			// Moderator routes must use Permissions::require_moderate.
			foreach ( array( '/admin/shorts/reports', '/admin/shorts/reports/(?P<id>\d+)/resolve' ) as $mod_route ) {
				$opts = $GLOBALS['__route_options'][ $mod_route ];
				if ( array( Permissions::class, 'require_moderate' ) !== ( $opts['permission_callback'] ?? null ) ) {
					throw new RuntimeException( $mod_route . ' moderatör izni kullanmıyor' );
				}
			}

			// Write routes must require login.
			foreach (
				array(
					'/shorts/(?P<id>\d+)/report',
					'/shorts/comments/(?P<id>\d+)/report',
					'/shorts/users/(?P<id>\d+)/view-profile',
					'/me/shorts/profile-views',
				) as $auth_route
			) {
				$opts = $GLOBALS['__route_options'][ $auth_route ];
				if ( array( AuthController::class, 'require_login' ) !== ( $opts['permission_callback'] ?? null ) ) {
					throw new RuntimeException( $auth_route . ' oturum izni kullanmıyor' );
				}
			}
		}
	);

	step(
		'pin_limit',
		static function () use ( $__make_short, $__lib_ctrl ): void {
			$ctrl = $__lib_ctrl();
			$v1   = $__make_short( array( 'user_id' => 20 ) );
			$v2   = $__make_short( array( 'user_id' => 20 ) );
			$v3   = $__make_short( array( 'user_id' => 20 ) );
			$v4   = $__make_short( array( 'user_id' => 20 ) );

			// Stranger cannot pin owner's video.
			$GLOBALS['__viewer'] = 21;
			$stranger            = $ctrl->pin( new WP_REST_Request( array( 'id' => $v1 ) ) );
			if ( ! $stranger instanceof WP_Error || 403 !== (int) ( $stranger->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( 'yabancı sabitlemede 403 beklenirdi' );
			}

			// Owner pins 3 videos.
			$GLOBALS['__viewer'] = 20;
			foreach ( array( $v1, $v2, $v3 ) as $vid ) {
				$res = $ctrl->pin( new WP_REST_Request( array( 'id' => $vid ) ) );
				if ( $res instanceof WP_Error || true !== ( $res->get_data()['pinned'] ?? false ) ) {
					throw new RuntimeException( 'sabitleme başarısız: ' . $vid );
				}
			}

			// 4th pin must fail with 409 PIN_LIMIT.
			$fourth = $ctrl->pin( new WP_REST_Request( array( 'id' => $v4 ) ) );
			if ( ! $fourth instanceof WP_Error
				|| 'PIN_LIMIT' !== $fourth->get_error_code()
				|| 409 !== (int) ( $fourth->get_error_data()['status'] ?? 0 )
			) {
				throw new RuntimeException( '4. sabitlemede 409 PIN_LIMIT beklenirdi' );
			}

			// Pinned videos appear first in GET /shorts/users/{id}/videos.
			$list  = $ctrl->user_videos( new WP_REST_Request( array( 'id' => 20, 'per_page' => 10, 'offset' => 0 ) ) );
			$items = $list->get_data()['items'] ?? array();
			if ( 4 !== count( $items ) ) {
				throw new RuntimeException( '4 video beklenirdi, gelen: ' . count( $items ) );
			}
			// The unpinned v4 must be last (index 3) even though it has the newest id.
			if ( $v4 !== (int) $items[3]['id'] || true === ( $items[3]['pinned'] ?? false ) ) {
				throw new RuntimeException( 'sabitlenenler en başta değil' );
			}
			if ( true !== ( $items[0]['pinned'] ?? false ) ) {
				throw new RuntimeException( 'ilk öğe pinned=true değil' );
			}

			// Unpinning one frees a slot for v4.
			$unpin = $ctrl->unpin( new WP_REST_Request( array( 'id' => $v1 ) ) );
			if ( $unpin instanceof WP_Error || false !== ( $unpin->get_data()['pinned'] ?? true ) ) {
				throw new RuntimeException( 'sabitleme kaldırma başarısız' );
			}
			$retry = $ctrl->pin( new WP_REST_Request( array( 'id' => $v4 ) ) );
			if ( $retry instanceof WP_Error || true !== ( $retry->get_data()['pinned'] ?? false ) ) {
				throw new RuntimeException( 'boşalan yuvaya sabitleme başarısız' );
			}
		}
	);

	step(
		'liked_tab_private_by_default',
		static function () use ( $__make_short, $__shorts_repo, $__lib_ctrl, &$__tok_meta ): void {
			$ctrl     = $__lib_ctrl();
			$pub_vid  = $__make_short( array( 'user_id' => 30, 'privacy' => 'public' ) );
			$priv_vid = $__make_short( array( 'user_id' => 31, 'privacy' => 'private' ) );

			$__shorts_repo->like( $pub_vid, 31 );
			$__shorts_repo->like( $priv_vid, 31 );

			// Default: stranger gets 403.
			$GLOBALS['__viewer'] = 32;
			$denied              = $ctrl->user_liked( new WP_REST_Request( array( 'id' => 31, 'per_page' => 20, 'offset' => 0 ) ) );
			if ( ! $denied instanceof WP_Error || 403 !== (int) ( $denied->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( 'beğenilenler varsayılan olarak gizli olmalı (403)' );
			}

			// Owner sees both their liked public and own private videos.
			$GLOBALS['__viewer'] = 31;
			$own                 = $ctrl->user_liked( new WP_REST_Request( array( 'id' => 31, 'per_page' => 20, 'offset' => 0 ) ) );
			if ( $own instanceof WP_Error || 2 !== count( $own->get_data()['items'] ?? array() ) ) {
				throw new RuntimeException( 'sahibi beğendiklerini göremedi' );
			}

			// Opt-in public: stranger now gets 200, but private video is still filtered out.
			$__tok_meta[31]['animeh_tok_liked_public'] = '1';
			$GLOBALS['__viewer']                       = 32;
			$opened                                    = $ctrl->user_liked( new WP_REST_Request( array( 'id' => 31, 'per_page' => 20, 'offset' => 0 ) ) );
			if ( $opened instanceof WP_Error ) {
				throw new RuntimeException( 'açık beğenilenler hata verdi: ' . $opened->get_error_code() );
			}
			$ids = array_map( static fn( array $x ): int => (int) $x['id'], $opened->get_data()['items'] ?? array() );
			if ( array( $pub_vid ) !== $ids ) {
				throw new RuntimeException( 'yabancıya gizli video sızdı veya açık video eksik: ' . implode( ',', $ids ) );
			}
		}
	);

	step(
		'collection_items_privacy',
		static function () use ( $__make_short, $__lib_ctrl ): void {
			$ctrl     = $__lib_ctrl();
			$pub_vid  = $__make_short( array( 'user_id' => 40, 'privacy' => 'public' ) );
			$priv_vid = $__make_short( array( 'user_id' => 40, 'privacy' => 'private' ) );

			$GLOBALS['__viewer'] = 40;

			// Name > 40 chars rejected with 400 NAME_TOO_LONG.
			$too_long = $ctrl->create_collection( new WP_REST_Request( array( 'name' => str_repeat( 'a', 41 ), 'is_public' => true ) ) );
			if ( ! $too_long instanceof WP_Error
				|| 'NAME_TOO_LONG' !== $too_long->get_error_code()
				|| 400 !== (int) ( $too_long->get_error_data()['status'] ?? 0 )
			) {
				throw new RuntimeException( '41 karakterlik koleksiyon adı 400 NAME_TOO_LONG dönmeli' );
			}

			$pub_col  = $ctrl->create_collection( new WP_REST_Request( array( 'name' => 'Açık Raf', 'is_public' => true ) ) );
			$priv_col = $ctrl->create_collection( new WP_REST_Request( array( 'name' => 'Gizli Raf', 'is_public' => false ) ) );
			if ( $pub_col instanceof WP_Error || $priv_col instanceof WP_Error ) {
				throw new RuntimeException( 'koleksiyon oluşturulamadı' );
			}

			$pub_col_id  = (int) $pub_col->get_data()['id'];
			$priv_col_id = (int) $priv_col->get_data()['id'];

			// Add both public and private videos into the public collection.
			$ctrl->add_collection_item( new WP_REST_Request( array( 'id' => $pub_col_id, 'short' => $pub_vid ) ) );
			$ctrl->add_collection_item( new WP_REST_Request( array( 'id' => $pub_col_id, 'short' => $priv_vid ) ) );

			// Owner sees both videos in collection.
			$owner_view = $ctrl->show_collection( new WP_REST_Request( array( 'id' => $pub_col_id, 'per_page' => 20, 'offset' => 0 ) ) );
			if ( 2 !== count( $owner_view->get_data()['items'] ?? array() ) ) {
				throw new RuntimeException( 'sahibi koleksiyondaki iki videoyu da görmeli' );
			}

			// Stranger opens the public collection: private video MUST be absent.
			$GLOBALS['__viewer'] = 41;
			$stranger_view       = $ctrl->show_collection( new WP_REST_Request( array( 'id' => $pub_col_id, 'per_page' => 20, 'offset' => 0 ) ) );
			if ( $stranger_view instanceof WP_Error ) {
				throw new RuntimeException( 'yabancı açık koleksiyonu açamadı' );
			}
			$ids = array_map( static fn( array $x ): int => (int) $x['id'], $stranger_view->get_data()['items'] ?? array() );
			if ( array( $pub_vid ) !== $ids ) {
				throw new RuntimeException( 'gizli video yabancının koleksiyon görünümüne sızdı: ' . implode( ',', $ids ) );
			}
			if ( 1 !== (int) ( $stranger_view->get_data()['collection']['item_count'] ?? -1 ) ) {
				throw new RuntimeException( 'gizli video item_count sayacına sızdı' );
			}

			// Stranger cannot open private collection or list it in user collections.
			$stranger_priv = $ctrl->show_collection( new WP_REST_Request( array( 'id' => $priv_col_id ) ) );
			if ( ! $stranger_priv instanceof WP_Error || 404 !== (int) ( $stranger_priv->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( 'gizli koleksiyon yabancıya 404 dönmeli' );
			}

			$user_cols = $ctrl->user_collections( new WP_REST_Request( array( 'id' => 40 ) ) )->get_data()['items'] ?? array();
			if ( 1 !== count( $user_cols ) || $pub_col_id !== (int) $user_cols[0]['id'] ) {
				throw new RuntimeException( 'yabancı yalnızca is_public koleksiyonları görmeli' );
			}
		}
	);

	step(
		'collection_contains_query',
		static function () use ( $__make_short, $__lib_ctrl, $__tok_sql ): void {
			$ctrl   = $__lib_ctrl();
			$vid    = $__make_short( array( 'user_id' => 45, 'privacy' => 'public' ) );
			$other  = $__make_short( array( 'user_id' => 45, 'privacy' => 'public' ) );

			$GLOBALS['__viewer'] = 45;

			$c1 = (int) $ctrl->create_collection( new WP_REST_Request( array( 'name' => 'Liste A', 'is_public' => false ) ) )->get_data()['id'];
			$c2 = (int) $ctrl->create_collection( new WP_REST_Request( array( 'name' => 'Liste B', 'is_public' => true ) ) )->get_data()['id'];
			$c3 = (int) $ctrl->create_collection( new WP_REST_Request( array( 'name' => 'Liste C', 'is_public' => false ) ) )->get_data()['id'];

			$ctrl->add_collection_item( new WP_REST_Request( array( 'id' => $c1, 'short' => $vid ) ) );
			$ctrl->add_collection_item( new WP_REST_Request( array( 'id' => $c2, 'short' => $other ) ) );

			// Without short_id: `contains` key is omitted.
			$plain = $ctrl->my_collections( new WP_REST_Request( array() ) )->get_data()['items'] ?? array();
			if ( 3 !== count( $plain ) || array_key_exists( 'contains', $plain[0] ) ) {
				throw new RuntimeException( 'short_id verilmezse contains anahtarı olmamalı' );
			}

			// With short_id: single batched query (no N+1) and accurate booleans.
			$before_queries = count( $__tok_sql->queries );
			$with_short     = $ctrl->my_collections( new WP_REST_Request( array( 'short_id' => $vid ) ) )->get_data()['items'] ?? array();
			$ran_queries    = count( $__tok_sql->queries ) - $before_queries;

			// 3 queries total: collections list + batched counts + batched contains (not 3 + N).
			if ( $ran_queries > 3 ) {
				throw new RuntimeException( 'contains sorgusunda N+1 oluştu: ' . $ran_queries . ' sorgu' );
			}

			$by_id = array();
			foreach ( $with_short as $item ) {
				$by_id[ (int) $item['id'] ] = $item;
			}
			if ( true !== ( $by_id[ $c1 ]['contains'] ?? null )
				|| false !== ( $by_id[ $c2 ]['contains'] ?? null )
				|| false !== ( $by_id[ $c3 ]['contains'] ?? null )
			) {
				throw new RuntimeException( 'contains bayrakları yanlış: ' . wp_json_encode( $by_id ) );
			}

			// Removing item flips contains back to false.
			$ctrl->remove_collection_item( new WP_REST_Request( array( 'id' => $c1, 'short' => $vid ) ) );
			$after = $ctrl->my_collections( new WP_REST_Request( array( 'short_id' => $vid ) ) )->get_data()['items'] ?? array();
			foreach ( $after as $item ) {
				if ( (int) $item['id'] === $c1 && false !== ( $item['contains'] ?? null ) ) {
					throw new RuntimeException( 'çıkarılan video için contains=false beklenirdi' );
				}
			}
		}
	);

	step(
		'playlists_own_videos_and_order',
		static function () use ( $__make_short, $__lib_ctrl ): void {
			$ctrl    = $__lib_ctrl();
			$mine_a  = $__make_short( array( 'user_id' => 50, 'privacy' => 'public' ) );
			$mine_b  = $__make_short( array( 'user_id' => 50, 'privacy' => 'public' ) );
			$mine_p  = $__make_short( array( 'user_id' => 50, 'privacy' => 'private' ) );
			$other_v = $__make_short( array( 'user_id' => 51, 'privacy' => 'public' ) );

			$GLOBALS['__viewer'] = 50;

			$bad_name = $ctrl->create_playlist( new WP_REST_Request( array( 'name' => str_repeat( 'ö', 41 ) ) ) );
			if ( ! $bad_name instanceof WP_Error || 'NAME_TOO_LONG' !== $bad_name->get_error_code() ) {
				throw new RuntimeException( 'oynatma listesi 41 karakterde NAME_TOO_LONG dönmeli' );
			}

			$pl    = $ctrl->create_playlist( new WP_REST_Request( array( 'name' => 'Seri 1' ) ) );
			$pl_id = (int) $pl->get_data()['id'];

			// Adding another user's video must fail with 403.
			$foreign = $ctrl->add_playlist_item( new WP_REST_Request( array( 'id' => $pl_id, 'short_id' => $other_v, 'position' => 1 ) ) );
			if ( ! $foreign instanceof WP_Error || 403 !== (int) ( $foreign->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( 'başkasının videosu oynatma listesine eklenememeli (403)' );
			}

			$ctrl->add_playlist_item( new WP_REST_Request( array( 'id' => $pl_id, 'short_id' => $mine_a, 'position' => 2 ) ) );
			$ctrl->add_playlist_item( new WP_REST_Request( array( 'id' => $pl_id, 'short_id' => $mine_b, 'position' => 1 ) ) );
			$ctrl->add_playlist_item( new WP_REST_Request( array( 'id' => $pl_id, 'short_id' => $mine_p, 'position' => 0 ) ) );

			// Stranger sees public items ordered by position (mine_b then mine_a), private excluded.
			$GLOBALS['__viewer'] = 51;
			$shown               = $ctrl->show_playlist( new WP_REST_Request( array( 'id' => $pl_id, 'per_page' => 20, 'offset' => 0 ) ) );
			$ids                 = array_map( static fn( array $x ): int => (int) $x['id'], $shown->get_data()['items'] ?? array() );
			if ( array( $mine_b, $mine_a ) !== $ids ) {
				throw new RuntimeException( 'oynatma listesi sırası/gizliliği yanlış: ' . implode( ',', $ids ) );
			}
		}
	);

	step(
		'profile_views_mutual',
		static function () use ( $__lib_ctrl, &$__tok_meta, $__tok_sql ): void {
			$ctrl = $__lib_ctrl();

			// Neither opted in -> not recorded.
			$GLOBALS['__viewer'] = 60;
			$r1                  = $ctrl->record_profile_view( new WP_REST_Request( array( 'id' => 61 ) ) );
			if ( false !== ( $r1->get_data()['recorded'] ?? true ) ) {
				throw new RuntimeException( 'iki taraf kapalıyken kaydedilmemeli' );
			}

			// Only viewer opted in -> not recorded.
			$__tok_meta[60]['animeh_tok_profile_views'] = '1';
			$r2                                         = $ctrl->record_profile_view( new WP_REST_Request( array( 'id' => 61 ) ) );
			if ( false !== ( $r2->get_data()['recorded'] ?? true ) ) {
				throw new RuntimeException( 'yalnız izleyen açıkken kaydedilmemeli' );
			}

			// Owner with setting off cannot read GET /me/shorts/profile-views.
			$GLOBALS['__viewer'] = 61;
			$blocked_read        = $ctrl->profile_views( new WP_REST_Request( array() ) );
			if ( ! $blocked_read instanceof WP_Error || 403 !== (int) ( $blocked_read->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( 'ayar kapalıyken profile-views 403 dönmeli' );
			}

			// Both opted in -> recorded once per day (INSERT IGNORE).
			$__tok_meta[61]['animeh_tok_profile_views'] = '1';
			$GLOBALS['__viewer']                        = 60;
			$r3                                         = $ctrl->record_profile_view( new WP_REST_Request( array( 'id' => 61 ) ) );
			$r4                                         = $ctrl->record_profile_view( new WP_REST_Request( array( 'id' => 61 ) ) );
			if ( true !== ( $r3->get_data()['recorded'] ?? false ) || true !== ( $r4->get_data()['recorded'] ?? false ) ) {
				throw new RuntimeException( 'karşılıklı açıkken kaydedilmeli' );
			}

			$count = (int) $__tok_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsSchema::profile_views() . ' WHERE owner_id = 61 AND viewer_id = 60'
			);
			if ( 1 !== $count ) {
				throw new RuntimeException( 'aynı gün tek satır olmalı, bulunan: ' . $count );
			}

			// Owner now reads profile views and sees viewer 60.
			$GLOBALS['__viewer'] = 61;
			$views               = $ctrl->profile_views( new WP_REST_Request( array() ) );
			if ( $views instanceof WP_Error ) {
				throw new RuntimeException( 'profile-views okunamadı: ' . $views->get_error_code() );
			}
			$items = $views->get_data()['items'] ?? array();
			if ( 1 !== count( $items ) || 60 !== (int) ( $items[0]['viewer']['id'] ?? 0 ) ) {
				throw new RuntimeException( 'profil görüntüleyen 60 görünmedi' );
			}
		}
	);

	step(
		'report_once',
		static function () use ( $__make_short, $__shorts_repo, $__rep_ctrl, $__tok_sql ): void {
			$ctrl       = $__rep_ctrl( false );
			$short_id   = $__make_short( array( 'user_id' => 70 ) );
			$comment_id = (int) $__shorts_repo->add_comment( $short_id, 70, 'bir yorum' );

			$GLOBALS['__viewer'] = 71;

			// Invalid reason -> 400 BAD_REASON.
			$bad = $ctrl->report_short( new WP_REST_Request( array( 'id' => $short_id, 'reason' => 'nonsense', 'note' => '' ) ) );
			if ( ! $bad instanceof WP_Error
				|| 'BAD_REASON' !== $bad->get_error_code()
				|| 400 !== (int) ( $bad->get_error_data()['status'] ?? 0 )
			) {
				throw new RuntimeException( 'geçersiz nedende 400 BAD_REASON beklenirdi' );
			}

			// First report creates one row; second report by same user does not open a second row.
			$first  = $ctrl->report_short( new WP_REST_Request( array( 'id' => $short_id, 'reason' => 'spam', 'note' => 'ilk' ) ) );
			$second = $ctrl->report_short( new WP_REST_Request( array( 'id' => $short_id, 'reason' => 'spam', 'note' => 'tekrar' ) ) );
			if ( $first instanceof WP_Error || $second instanceof WP_Error ) {
				throw new RuntimeException( 'şikâyet başarısız' );
			}
			if ( true !== ( $first->get_data()['created'] ?? false ) || false !== ( $second->get_data()['created'] ?? true ) ) {
				throw new RuntimeException( 'ikinci şikâyette created=false beklenirdi' );
			}

			$short_reports = (int) $__tok_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsSchema::reports() . " WHERE reporter_id = 71 AND target_kind = 'short' AND target_id = {$short_id}"
			);
			if ( 1 !== $short_reports ) {
				throw new RuntimeException( 'aynı video için 1 satır olmalı, bulunan: ' . $short_reports );
			}

			// Same idempotency for comment report.
			$c1 = $ctrl->report_comment( new WP_REST_Request( array( 'id' => $comment_id, 'reason' => 'harassment', 'note' => 'küfür' ) ) );
			$c2 = $ctrl->report_comment( new WP_REST_Request( array( 'id' => $comment_id, 'reason' => 'harassment', 'note' => 'tekrar' ) ) );
			if ( $c1 instanceof WP_Error || $c2 instanceof WP_Error ) {
				throw new RuntimeException( 'yorum şikâyeti başarısız' );
			}
			$comment_reports = (int) $__tok_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsSchema::reports() . " WHERE reporter_id = 71 AND target_kind = 'comment' AND target_id = {$comment_id}"
			);
			if ( 1 !== $comment_reports ) {
				throw new RuntimeException( 'aynı yorum için 1 satır olmalı, bulunan: ' . $comment_reports );
			}
		}
	);

	step(
		'report_remove_closes',
		static function () use ( $__make_short, $__shorts_repo, $__rep_ctrl, $__tok_sql ): void {
			$user_ctrl = $__rep_ctrl( false );
			$mod_ctrl  = $__rep_ctrl( true );

			$short_id = $__make_short( array( 'user_id' => 80 ) );

			// Two reporters report the same short.
			$GLOBALS['__viewer'] = 81;
			$r1                  = $user_ctrl->report_short( new WP_REST_Request( array( 'id' => $short_id, 'reason' => 'violence', 'note' => '' ) ) );
			$GLOBALS['__viewer'] = 82;
			$user_ctrl->report_short( new WP_REST_Request( array( 'id' => $short_id, 'reason' => 'hate', 'note' => '' ) ) );

			$report_id = (int) $r1->get_data()['id'];

			// Moderator resolves with remove: video is deleted and no open reports remain for it.
			$GLOBALS['__viewer'] = 1;
			$resolved            = $mod_ctrl->resolve( new WP_REST_Request( array( 'id' => $report_id, 'action' => 'remove' ) ) );
			if ( $resolved instanceof WP_Error || true !== ( $resolved->get_data()['ok'] ?? false ) ) {
				throw new RuntimeException( 'remove çözümleme başarısız' );
			}

			if ( null !== $__shorts_repo->find( $short_id, 80 ) ) {
				throw new RuntimeException( 'remove videoyu silmedi' );
			}

			$open_short = (int) $__tok_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsSchema::reports() . " WHERE target_kind = 'short' AND target_id = {$short_id} AND status = 'open'"
			);
			if ( 0 !== $open_short ) {
				throw new RuntimeException( 'kaldırılan videonun açık raporu kaldı: ' . $open_short );
			}

			// Comment remove also deletes the comment and closes all open reports on that comment.
			$short2     = $__make_short( array( 'user_id' => 80 ) );
			$comment_id = (int) $__shorts_repo->add_comment( $short2, 83, 'kötü yorum' );

			$GLOBALS['__viewer'] = 81;
			$cr1                 = $user_ctrl->report_comment( new WP_REST_Request( array( 'id' => $comment_id, 'reason' => 'hate', 'note' => '' ) ) );
			$GLOBALS['__viewer'] = 82;
			$user_ctrl->report_comment( new WP_REST_Request( array( 'id' => $comment_id, 'reason' => 'spam', 'note' => '' ) ) );

			$GLOBALS['__viewer'] = 1;
			$mod_ctrl->resolve( new WP_REST_Request( array( 'id' => (int) $cr1->get_data()['id'], 'action' => 'remove' ) ) );

			if ( null !== $__shorts_repo->comment( $comment_id ) ) {
				throw new RuntimeException( 'remove yorumu silmedi' );
			}

			$open_comment = (int) $__tok_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsSchema::reports() . " WHERE target_kind = 'comment' AND target_id = {$comment_id} AND status = 'open'"
			);
			if ( 0 !== $open_comment ) {
				throw new RuntimeException( 'kaldırılan yorumun açık raporu kaldı: ' . $open_comment );
			}
		}
	);

	step(
		'report_non_moderator_403',
		static function () use ( $__rep_ctrl ): void {
			$ctrl                = $__rep_ctrl( false );
			$GLOBALS['__viewer'] = 90;

			$list = $ctrl->admin_index( new WP_REST_Request( array( 'status' => 'open', 'offset' => 0 ) ) );
			if ( ! $list instanceof WP_Error || 403 !== (int) ( $list->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( 'moderatör olmayan GET /admin/shorts/reports 403 dönmeli' );
			}

			$resolve = $ctrl->resolve( new WP_REST_Request( array( 'id' => 1, 'action' => 'dismiss' ) ) );
			if ( ! $resolve instanceof WP_Error || 403 !== (int) ( $resolve->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( 'moderatör olmayan resolve 403 dönmeli' );
			}
		}
	);

	step(
		'report_admin_target_preview',
		static function () use ( $__make_short, $__shorts_repo, $__rep_ctrl, $__tok_sql ): void {
			$user_ctrl = $__rep_ctrl( false );
			$mod_ctrl  = $__rep_ctrl( true );

			$long_desc  = str_repeat( 'anime ', 30 );
			$short_id   = $__make_short(
				array(
					'user_id'     => 91,
					'slug'        => 'preview-short-91',
					'description' => $long_desc,
				)
			);
			$comment_id = (int) $__shorts_repo->add_comment( $short_id, 92, 'Bu şikâyet edilen yorum metni' );

			$GLOBALS['__viewer'] = 93;
			$r_short             = $user_ctrl->report_short( new WP_REST_Request( array( 'id' => $short_id, 'reason' => 'spam', 'note' => 'not' ) ) );
			$r_comment           = $user_ctrl->report_comment( new WP_REST_Request( array( 'id' => $comment_id, 'reason' => 'hate', 'note' => '' ) ) );
			$short_rep_id        = (int) $r_short->get_data()['id'];
			$comment_rep_id      = (int) $r_comment->get_data()['id'];

			$GLOBALS['__viewer'] = 1;
			$list                = $mod_ctrl->admin_index( new WP_REST_Request( array( 'status' => 'open', 'offset' => 0, 'per_page' => 30 ) ) );
			if ( $list instanceof WP_Error ) {
				throw new RuntimeException( 'admin_index hata verdi' );
			}

			$by_id = array();
			foreach ( $list->get_data()['items'] ?? array() as $item ) {
				$by_id[ (int) $item['id'] ] = $item;
			}

			$sp = $by_id[ $short_rep_id ]['target'] ?? null;
			if ( ! is_array( $sp )
				|| $short_id !== (int) ( $sp['id'] ?? 0 )
				|| 'preview-short-91' !== (string) ( $sp['slug'] ?? '' )
				|| ! array_key_exists( 'cover_url', $sp )
				|| mb_strlen( (string) ( $sp['description'] ?? '' ), 'UTF-8' ) > 120
				|| '' === (string) ( $sp['creator_name'] ?? '' )
			) {
				throw new RuntimeException( 'video şikâyet önizlemesi eksik/hatalı: ' . wp_json_encode( $sp ) );
			}

			$cp = $by_id[ $comment_rep_id ]['target'] ?? null;
			if ( ! is_array( $cp )
				|| 'Bu şikâyet edilen yorum metni' !== (string) ( $cp['body'] ?? '' )
				|| '' === (string) ( $cp['author_name'] ?? '' )
			) {
				throw new RuntimeException( 'yorum şikâyet önizlemesi eksik/hatalı: ' . wp_json_encode( $cp ) );
			}

			// Simulate deleted target while keeping report row: target preview must be null.
			$__tok_sql->delete( ShortsSchema::comments(), array( 'id' => $comment_id ) );
			$after_del = $mod_ctrl->admin_index( new WP_REST_Request( array( 'status' => 'open', 'offset' => 0, 'per_page' => 30 ) ) );
			$found     = null;
			foreach ( $after_del->get_data()['items'] ?? array() as $item ) {
				if ( (int) $item['id'] === $comment_rep_id ) {
					$found = $item;
					break;
				}
			}
			if ( ! is_array( $found ) || ! array_key_exists( 'target', $found ) || null !== $found['target'] ) {
				throw new RuntimeException( 'silinmiş hedef için target=null beklenirdi' );
			}
		}
	);

	step(
		'B6/B7 dış HTTP yapmıyor ve yasak tablolara dokunmuyor',
		static function () use ( $__tok_sql ): void {
			if ( array() !== animeh_http_log() ) {
				throw new RuntimeException( 'REST isteği içinde dış HTTP yapıldı: ' . implode( ', ', animeh_http_log() ) );
			}

			$forbidden = array( 'animeh_history', 'animeh_points', 'animeh_user_lists' );
			foreach ( $__tok_sql->queries as $sql ) {
				foreach ( $forbidden as $table ) {
					if ( str_contains( (string) $sql, $table ) ) {
						throw new RuntimeException( 'yasak tabloya dokunuldu: ' . $table . "\n" . $sql );
					}
				}
			}
		}
	);
} finally {
	$GLOBALS['wpdb']     = $__prev_wpdb;
	$GLOBALS['__viewer'] = $__prev_viewer;
}

if ( $__tok_lib_standalone ) {
	echo "\n" . $passed . '/' . ( $passed + $failures ) . " kontrol geçti\n";
	exit( $failures > 0 ? 1 : 0 );
}
