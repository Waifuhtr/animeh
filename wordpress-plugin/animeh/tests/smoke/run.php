<?php
/**
 * Does the plugin actually run?
 *
 * Usage: php wordpress-plugin/animeh/tests/smoke/run.php
 *
 * `tests/run.php` proves the pure logic is right. This proves the WordPress
 * layer loads, registers and executes — the half that `php -l` waves through
 * and that unit tests never touch.
 *
 * It exists because of a real 500: a `use` statement that an edit failed to
 * add, so `ChapterNumber::whole()` in `Rest/` resolved to
 * `Animeh\Rest\ChapterNumber` and fatalled. It only fired when the catalogue
 * had a row to format, so every check that ran against an empty database
 * passed it through.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

require __DIR__ . '/wordpress.php';
require __DIR__ . '/rows.php';

use Animeh\Rest\CatalogController;
use Animeh\Rest\MangaController;
use Animeh\Rest\RewardsController;
use Animeh\Rest\AppPage;
use Animeh\Rest\ShortsController;
use Animeh\Rest\ShortsSocialController;
use Animeh\Storage\B2Client;
use Animeh\Storage\StorageSettings;
use Animeh\Storage\CatalogSchema;
use Animeh\Storage\LeaderboardRepository;
use Animeh\Storage\ShortsSchema;
use Animeh\Storage\ShortsRepository;
use Animeh\Storage\UserDataRepository;
use Animeh\Storage\MangaBridge;

$failures = 0;
$passed   = 0;

/**
 * Run one check.
 *
 * @param string   $name Description.
 * @param callable $body The check.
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

$wpdb = $GLOBALS['wpdb'];

function same_values( array $want, array $got ): void {
	if ( $want !== $got ) {
		throw new RuntimeException( var_export( $want, true ) . ' bekleniyordu, ' . var_export( $got, true ) . ' geldi' );
	}
}

/* ── Every class loads ───────────────────────────────────────────────── */

echo "\nSınıflar yükleniyor\n";

$src   = dirname( __DIR__, 2 ) . '/src/';
$files = new RecursiveIteratorIterator( new RecursiveDirectoryIterator( $src ) );

foreach ( $files as $file ) {
	if ( ! $file->isFile() || 'php' !== $file->getExtension() ) {
		continue;
	}

	$class = 'Animeh\\' . str_replace( '/', '\\', substr( $file->getPathname(), strlen( $src ), -4 ) );

	step(
		$class,
		static function () use ( $class ): void {
			if ( ! class_exists( $class ) && ! interface_exists( $class ) ) {
				throw new RuntimeException( 'yüklenemedi' );
			}
		}
	);
}

/* ── Every route registers ───────────────────────────────────────────── */

echo "\nRotalar kaydediliyor\n";

$controllers = array(
	'AuthController', 'CatalogController', 'MeController', 'CommunityController',
	'SocialController', 'AdminController', 'RewardsController', 'MangaController',
	'StorageController', 'FontsController', 'TestController', 'MigrationController',
	// AnimehTok was missing from this list, so its forty-odd routes had never
	// once been registered here — the one check that would have run the
	// argument definitions rather than reading them.
	'ShortsController',
);

foreach ( $controllers as $controller ) {
	$fqcn = 'Animeh\\Rest\\' . $controller;

	step(
		$controller,
		static function () use ( $fqcn ): void {
			( new $fqcn() )->register_routes();
		}
	);
}

/* ── The read paths the app opens with ───────────────────────────────── */

echo "\nUygulamanın açılışta çağırdığı uçlar\n";

// With rows, because an empty catalogue never reaches a payload builder —
// which is exactly how the bug this file was written for got through.
$wpdb->rows = array(
	'works'    => array( animeh_work_row(), animeh_work_row( array( 'id' => 2, 'kind' => 'manga', 'slug' => 'm' ) ) ),
	'episodes' => array( animeh_episode_row() ),
);

step(
	'GET /catalog/home',
	static function (): void {
		$data = ( new CatalogController() )->home()->get_data();

		foreach ( array( 'hero', 'popular', 'recently_added', 'airing', 'latest_episodes', 'latest_chapters', 'manga', 'continue' ) as $key ) {
			if ( ! array_key_exists( $key, $data ) ) {
				throw new RuntimeException( "eksik alan: {$key}" );
			}
		}
	}
);

step(
	'GET /catalog/works',
	static function (): void {
		( new CatalogController() )->works( new WP_REST_Request( array( 'page' => 1, 'per_page' => 20, 'sort' => 'recent' ) ) );
	}
);

step(
	'ana sayfanın anime rayları manga çekmiyor',
	static function () use ( $wpdb ): void {
		$wpdb->queries = array();

		( new CatalogController() )->home();

		// hero, popular, recently_added and airing all select from `works`
		// without naming a kind, and rely on the repository defaulting to
		// anime. That default is load-bearing: drop it and a manga appears in
		// the slider, under "Popüler", and — an ongoing manga carries status
		// `airing` too — under "Yayında", while the rails built for manga sit
		// below showing the same covers again.
		$works = array_filter(
			$wpdb->queries,
			static fn( $sql ): bool => str_contains( (string) $sql, 'animeh_works' )
				&& ! str_contains( (string) $sql, 'animeh_episodes' )
		);

		if ( array() === $works ) {
			throw new RuntimeException( 'works hiç sorgulanmadı' );
		}

		foreach ( $works as $sql ) {
			if ( ! str_contains( (string) $sql, 'kind = ' ) ) {
				throw new RuntimeException(
					'tür süzgeci olmayan sorgu: ' . substr( preg_replace( '/\s+/', ' ', (string) $sql ), 0, 160 )
				);
			}
		}
	}
);

step(
	'GET /catalog/works?format= süzüyor',
	static function () use ( $wpdb ): void {
		$wpdb->queries = array();

		( new CatalogController() )->works(
			new WP_REST_Request(
				array( 'page' => 1, 'per_page' => 20, 'sort' => 'recent', 'format' => 'TV' )
			)
		);

		// The discover screen's chips are only as real as this clause: without
		// it every chip returns the whole catalogue and the filter is a lie.
		$filtered = array_filter(
			$wpdb->queries,
			static fn( $sql ): bool => str_contains( (string) $sql, 'format = ' )
		);

		if ( array() === $filtered ) {
			throw new RuntimeException( 'format süzgeci sorguya girmedi' );
		}
	}
);

step(
	'GET /catalog/genres — raf başına ayrı',
	static function () use ( $wpdb ): void {
		foreach ( array( 'anime', 'manga' ) as $kind ) {
			$wpdb->queries = array();

			( new CatalogController() )->genres( new WP_REST_Request( array( 'kind' => $kind ) ) );

			// Two shelves, two vocabularies. Unfiltered this answered with both
			// at once, so the manga tab offered "Aksiyon" and "Shounen" — names
			// the anime catalogue uses — and every one returned nothing.
			$asked = array_filter(
				$wpdb->queries,
				static fn( $sql ): bool => str_contains( (string) $sql, 'SELECT genres FROM' )
			);

			if ( array() === $asked ) {
				throw new RuntimeException( 'türler hiç sorgulanmadı' );
			}

			foreach ( $asked as $sql ) {
				if ( ! str_contains( (string) $sql, 'kind = ' ) ) {
					throw new RuntimeException( "tür sorgusunda raf süzgeci yok ({$kind})" );
				}
			}
		}
	}
);

step(
	'GET /leaderboard',
	static function (): void {
		( new RewardsController() )->leaderboard(
			new WP_REST_Request( array( 'metric' => 'episodes', 'limit' => 25 ) )
		);
	}
);

step(
	'GET /admin/manga/bridge',
	static function (): void {
		( new MangaController() )->bridge_status();
	}
);

/* ── A row written before the newest columns existed ─────────────────── */

echo "\nEski şemadan gelen satırlar\n";

$legacy_work = animeh_work_row();
unset( $legacy_work['author'], $legacy_work['nh_id'] );

$legacy_episode = animeh_episode_row();
unset( $legacy_episode['work_kind'], $legacy_episode['page_count'] );

$wpdb->rows = array(
	'works'    => array( $legacy_work ),
	'episodes' => array( $legacy_episode ),
);

step(
	'yeni sütunları olmayan satırlarla /catalog/home',
	static function (): void {
		( new CatalogController() )->home();
	}
);

// A decimal column comes back from MySQL as a string.
$wpdb->rows = array(
	'works'    => array( animeh_work_row( array( 'kind' => 'manga' ) ) ),
	'episodes' => array( animeh_episode_row( array( 'number' => '10.50' ) ) ),
);

step(
	'ondalıklı bölüm numarası "10.5" olarak gidiyor',
	static function (): void {
		$rail = ( new CatalogController() )->home()->get_data()['latest_chapters'];

		if ( array() === $rail ) {
			throw new RuntimeException( 'manga rayı boş geldi' );
		}
		if ( '10.5' !== $rail[0]['number_label'] ) {
			throw new RuntimeException( 'number_label: ' . var_export( $rail[0]['number_label'], true ) );
		}
		if ( 10 !== $rail[0]['number'] ) {
			throw new RuntimeException( 'number: ' . var_export( $rail[0]['number'], true ) );
		}
	}
);

/* ── Watching and reading are counted apart ──────────────────────────── */

echo "\nİstatistikler\n";

step(
	'izleme istatistiği yalnızca animeyi sayıyor',
	static function () use ( $wpdb ): void {
		$wpdb->queries = array();

		( new UserDataRepository() )->stats( 7 );

		$counted = array_filter(
			$wpdb->queries,
			static fn( $sql ): bool => str_contains( (string) $sql, 'animeh_history' )
		);

		if ( array() === $counted ) {
			throw new RuntimeException( 'geçmiş hiç sorgulanmadı' );
		}

		// Every history query behind the profile numbers has to say which
		// shelf it means. A chapter is an episode row and a page counts as a
		// second, so an unfiltered one adds reading to "izlenen bölüm".
		foreach ( $counted as $sql ) {
			if ( ! str_contains( (string) $sql, 'w.kind' ) ) {
				throw new RuntimeException(
					'tür süzgeci olmayan sorgu: ' . substr( preg_replace( '/\s+/', ' ', (string) $sql ), 0, 160 )
				);
			}
		}
	}
);

step(
	'sıralama tablosu da yalnızca anime',
	static function () use ( $wpdb ): void {
		$wpdb->queries = array();

		LeaderboardRepository::standing( LeaderboardRepository::METRIC_EPISODES, 7 );

		foreach ( $wpdb->queries as $sql ) {
			if ( str_contains( (string) $sql, 'animeh_history' ) && ! str_contains( (string) $sql, 'w.kind' ) ) {
				throw new RuntimeException(
					'tür süzgeci olmayan sorgu: ' . substr( preg_replace( '/\s+/', ' ', (string) $sql ), 0, 160 )
				);
			}
		}
	}
);

step(
	'profil manga bloğunu da veriyor',
	static function (): void {
		$stats = ( new UserDataRepository() )->stats( 7 );

		if ( ! isset( $stats['manga'] ) || ! is_array( $stats['manga'] ) ) {
			throw new RuntimeException( 'manga bloğu yok: ' . wp_json_encode( array_keys( $stats ) ) );
		}

		foreach ( array( 'chapters_started', 'chapters_completed', 'pages_read', 'works_completed' ) as $key ) {
			if ( ! array_key_exists( $key, $stats['manga'] ) ) {
				throw new RuntimeException( 'eksik alan: ' . $key );
			}
		}
	}
);

step(
	'ana sayfa rayları altı ve on ile sınırlı',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array();

		$home = ( new CatalogController() )->home()->get_data();

		foreach ( array( 'latest_episodes' => 6, 'latest_chapters' => 6, 'manga' => 10 ) as $rail => $cap ) {
			if ( ! array_key_exists( $rail, $home ) ) {
				throw new RuntimeException( 'ray yok: ' . $rail );
			}
			if ( count( $home[ $rail ] ) > $cap ) {
				throw new RuntimeException( $rail . ': ' . count( $home[ $rail ] ) . ' > ' . $cap );
			}
		}
	}
);

/* ── The schema, as dbDelta will read it ─────────────────────────────── */

echo "\nŞema\n";

$GLOBALS['__delta'] = array();
CatalogSchema::install();
// AnimehTok's tables go through the same three checks below rather than
// growing their own: the `author` bug was a comment inside a CREATE TABLE, and
// nothing about that hazard is specific to the catalog.
ShortsSchema::install();

step(
	'her tablo dbDelta\'ya gidiyor',
	static function (): void {
		if ( count( $GLOBALS['__delta'] ) < 20 ) {
			throw new RuntimeException( 'tablo sayısı: ' . count( $GLOBALS['__delta'] ) );
		}
	}
);

step(
	'yazdığım her sütunu dbDelta da görüyor',
	static function (): void {
		foreach ( $GLOBALS['__delta'] as $statement ) {
			preg_match( '|CREATE TABLE ([^ ]+)|', $statement, $named );
			$table = $named[1] ?? '?';

			if ( 1 !== preg_match( '/CREATE TABLE\s+\S+\s*\((.*)\)[^)]*$/ms', $statement, $parts ) ) {
				throw new RuntimeException( $table . ': ifade ayrıştırılamadı' );
			}

			$declared = array_keys( CatalogSchema::columns_in( $parts[1] ) );
			$visible  = animeh_delta_columns( $statement );

			// This is the check that was missing. `author` was declared and
			// invisible, because a semicolon inside the comment above it cut
			// the statement in half where dbDelta splits.
			$lost = array_diff( $declared, $visible );
			if ( array() !== $lost ) {
				throw new RuntimeException( $table . ': dbDelta görmüyor — ' . implode( ', ', $lost ) );
			}

			// And nothing invented: a comment line read as a column produces
			// an ALTER that cannot parse.
			$extra = array_diff( $visible, $declared );
			if ( array() !== $extra ) {
				throw new RuntimeException( $table . ': sütun olmayan şey sütun sanılıyor — ' . implode( ', ', $extra ) );
			}
		}
	}
);

step(
	'dbDelta\'ya giden ifadede yorum ve iç noktalı virgül yok',
	static function (): void {
		foreach ( $GLOBALS['__delta'] as $statement ) {
			preg_match( '|CREATE TABLE ([^ ]+)|', $statement, $named );
			$table = $named[1] ?? '?';

			if ( 1 === preg_match( '/^\s*--/m', $statement ) ) {
				throw new RuntimeException( $table . ': SQL yorumu kaldı' );
			}
			if ( substr_count( rtrim( $statement, "; \n" ), ';' ) > 0 ) {
				throw new RuntimeException( $table . ': ifadenin içinde noktalı virgül var' );
			}
		}
	}
);

step(
	'AnimehTok tabloları şemada',
	static function (): void {
		$want = array(
			'animeh_shorts',
			'animeh_short_tags',
			'animeh_short_likes',
			'animeh_short_saves',
			'animeh_short_comments',
			'animeh_short_comment_likes',
			'animeh_short_sounds',
			'animeh_short_follows',
			'animeh_short_views',
		);

		$seen = array();
		foreach ( $GLOBALS['__delta'] as $statement ) {
			if ( 1 === preg_match( '|CREATE TABLE (\S+)|', $statement, $named ) ) {
				$seen[] = $named[1];
			}
		}

		foreach ( $want as $suffix ) {
			$found = false;
			foreach ( $seen as $table ) {
				if ( str_ends_with( $table, $suffix ) ) {
					$found = true;
					break;
				}
			}

			if ( ! $found ) {
				throw new RuntimeException( 'eksik tablo: ' . $suffix );
			}
		}
	}
);

step(
	'manga sütunları şemada',
	static function (): void {
		foreach ( $GLOBALS['__delta'] as $statement ) {
			if ( ! str_contains( $statement, 'animeh_works' ) ) {
				continue;
			}

			foreach ( array( 'author', 'nh_id', 'kind' ) as $column ) {
				if ( ! in_array( $column, animeh_delta_columns( $statement ), true ) ) {
					throw new RuntimeException( 'works tablosunda ' . $column . ' yok' );
				}
			}

			return;
		}

		throw new RuntimeException( 'works tablosu hiç gitmedi' );
	}
);

/* ── Manga: the paths that live inside wp_remote_get ─────────────────── */

echo "\nManga içe aktarma ve kaynaklar\n";

$wpdb->rows = array();

// The bridge, as her site answers it.
update_option(
	'animeh_manga_bridge',
	array(
		'url'          => 'https://manga.test/wp-json/animeh-bridge/v1',
		'key'          => 'bridge-key',
		'connected_at' => '',
		'site'         => 'Manga',
	),
	false
);

$bridge_manga = array(
	'items' => array(
		array(
			'id'            => 41,
			'slug'          => 'ornek-manga',
			'title'         => 'Örnek Manga',
			'synopsis'      => 'Bir açıklama.',
			'permalink'     => 'https://manga.test/manga/ornek-manga/',
			'cover'         => 'https://f004.backblazeb2.com/file/kova/kapak.jpg',
			'modified_gmt'  => '2026-01-02 03:04:05',
			'created_gmt'   => '2025-12-01 00:00:00',
			'meta'          => array(
				'alternative_titles' => 'Example Manga',
				'year'               => 2024,
				'score'              => 8.4,
				'mal_id'             => 1234,
				'author'             => 'Bir Yazar',
				'nsfw'               => false,
			),
			'characters'    => array(),
			'taxonomies'    => array(
				'genre'  => array( 'Aksiyon', 'Dram' ),
				'status' => array( 'Devam Ediyor' ),
				'artist' => array( 'Bir Çizer' ),
			),
			'chapter_count' => 2,
		),
	),
	'page'  => 1,
	'pages' => 1,
	'total' => 1,
);

$bridge_chapters = array(
	'items' => array(
		array(
			'id'           => 501,
			'manga_id'     => 41,
			'number'       => '10.5',
			'title'        => 'Bölüm 10.5',
			'permalink'    => 'https://manga.test/bolum/501/',
			'created_gmt'  => '2026-01-02 03:04:05',
			'modified_gmt' => '2026-01-02 03:04:05',
			'storage'      => 'b2',
			'path'         => 'manga/41/10-5',
			'pages'        => array(
				array(
					'position' => 1,
					'file'     => '01.webp',
					'url'      => 'https://f004.backblazeb2.com/file/kova/manga/41/10-5/01.webp',
					'fallback' => 'https://kova.s3.eu-central-003.backblazeb2.com/manga/41/10-5/01.webp',
				),
			),
		),
	),
	'page'  => 1,
	'pages' => 1,
	'total' => 1,
);

step(
	'köprü adresi: sitenin kendi adresi de kabul ediliyor',
	static function (): void {
		$expected = 'https://manga.test/wp-json/animeh-bridge/v1';

		foreach (
			array(
				'https://manga.test',
				'https://manga.test/',
				'https://manga.test/wp-json',
				'https://manga.test/wp-json/animeh-bridge/v1',
				'https://manga.test/wp-json/animeh-bridge/v1/',
			) as $typed
		) {
			$stored = MangaBridge::save( $typed, 'bridge-key' );

			if ( $expected !== $stored['url'] ) {
				throw new RuntimeException( $typed . ' → ' . $stored['url'] );
			}
		}
	}
);

step(
	'köprü adresi yanlışsa istek nereye gidiyor',
	static function (): void {
		animeh_http_reset();
		MangaBridge::save( 'https://manga.test', 'bridge-key' );
		MangaBridge::manga( 1, 3 );

		$asked = animeh_http_log()[0] ?? '';
		if ( ! str_starts_with( $asked, 'https://manga.test/wp-json/animeh-bridge/v1/manga?' ) ) {
			throw new RuntimeException( 'istek: ' . $asked );
		}
	}
);

step(
	'POST /admin/manga/sync — köprü yanıt veriyor',
	static function () use ( $bridge_manga, $bridge_chapters ): void {
		animeh_http_reset();
		animeh_http_reply( '/manga?', 200, $bridge_manga );
		animeh_http_reply( '/manga/41/chapters', 200, $bridge_chapters );

		$response = ( new MangaController() )->sync( new WP_REST_Request( array( 'page' => 1, 'reset' => true ) ) );

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}

		$data = $response->get_data();
		if ( true !== $data['done'] ) {
			throw new RuntimeException( 'done değil: ' . var_export( $data['done'], true ) );
		}
		if ( array() === $data['imported'] ) {
			throw new RuntimeException( 'hiç manga aktarılmadı' );
		}
		if ( 1 !== $data['chapters'] ) {
			throw new RuntimeException( 'bölüm sayısı: ' . var_export( $data['chapters'], true ) );
		}
	}
);

step(
	'POST /admin/manga/sync — köprü ulaşılamıyor, sebebi yazıyor',
	static function (): void {
		animeh_http_reset();

		$response = ( new MangaController() )->sync( new WP_REST_Request( array( 'page' => 1 ) ) );

		if ( ! $response instanceof WP_Error ) {
			throw new RuntimeException( 'hata bekleniyordu' );
		}
		if ( '' === $response->get_error_message() ) {
			throw new RuntimeException( 'mesajsız hata' );
		}
	}
);

step(
	'yazamayan içe aktarma "tamamlandı" demiyor',
	static function () use ( $wpdb, $bridge_manga, $bridge_chapters ): void {
		animeh_http_reset();
		animeh_http_reply( '/manga?', 200, $bridge_manga );
		animeh_http_reply( '/manga/41/chapters', 200, $bridge_chapters );

		// What her site actually did: the works table had no `author` column,
		// so every insert was refused. The run reported nine pages and
		// "tamamlandı" while importing nothing.
		$wpdb->fail_insert = "Unknown column 'author' in 'INSERT INTO'";

		$response = ( new MangaController() )->sync( new WP_REST_Request( array( 'page' => 1, 'reset' => true ) ) );

		$wpdb->fail_insert = '';

		if ( ! $response instanceof WP_Error ) {
			throw new RuntimeException(
				'başarı bildirildi: ' . wp_json_encode( $response->get_data() )
			);
		}
		if ( ! str_contains( $response->get_error_message(), 'author' ) ) {
			throw new RuntimeException( 'sebep kayboldu: ' . $response->get_error_message() );
		}
	}
);

step(
	'ulaşılamayan köprü bir kez daha deneniyor',
	static function (): void {
		animeh_http_reset();
		MangaBridge::save( 'https://manga.test', 'bridge-key' );

		$result = MangaBridge::manga( 1, 3 );

		if ( ! $result instanceof WP_Error ) {
			throw new RuntimeException( 'hata bekleniyordu' );
		}
		if ( 2 !== count( animeh_http_log() ) ) {
			throw new RuntimeException( 'deneme sayısı: ' . count( animeh_http_log() ) );
		}
	}
);

step(
	'yanıt veren köprü ikinci kez sorulmuyor',
	static function () use ( $bridge_manga ): void {
		animeh_http_reset();
		// A 500 is an answer: asking again would only double the wait.
		animeh_http_reply( '/manga?', 500, '' );

		MangaBridge::manga( 1, 3 );

		if ( 1 !== count( animeh_http_log() ) ) {
			throw new RuntimeException( 'deneme sayısı: ' . count( animeh_http_log() ) );
		}
	}
);

step(
	'POST /admin/manga/mirror',
	static function (): void {
		animeh_http_reset();
		update_option(
			'animeh_storage',
			array(
				'region'        => 'eu-central-003',
				'bucket'        => 'kova',
				'endpoint'      => 'https://s3.eu-central-003.backblazeb2.com',
				'key_id'        => 'anahtar',
				'secret'        => '',
				'public_bucket' => true,
			),
			false
		);

		$response = ( new MangaController() )->mirror();

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}
	}
);

step(
	'kopyalanamayan bir parti sonsuza kadar denenmiyor',
	static function () use ( $wpdb ): void {
		animeh_http_reset();

		// Pages whose source will not answer: exactly the rows that used to
		// come back copied: 0 with failures, which the app read as "keep
		// asking" and looped on forever.
		$wpdb->rows = array(
			'sources' => array(
				array(
					'id'           => 1,
					'episode_id'   => 1,
					'external_url' => 'https://kaynak.test/1.jpg',
					'label'        => '1.jpg',
					'sort_order'   => 1,
					'number'       => '1.00',
					'slug'         => 'ornek-manga',
				),
			),
		);

		$response = ( new MangaController() )->mirror();

		$wpdb->rows = array();

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}

		$data = $response->get_data();

		if ( 0 !== $data['copied'] || array() === $data['failed'] ) {
			throw new RuntimeException( wp_json_encode( $data ) );
		}
		// Not partial: the clock had nothing to do with it, so the app knows
		// asking again would hand back the same rows.
		if ( false !== $data['partial'] ) {
			throw new RuntimeException( 'partial: ' . var_export( $data['partial'], true ) );
		}
	}
);

step(
	'GET /admin/manga/search?source=gallery — kapalıyken sebebi söylüyor',
	static function (): void {
		animeh_http_reset();
		update_option( 'animeh_gallery_source', array( 'enabled' => false, 'key' => '' ), false );

		$response = ( new MangaController() )->search(
			new WP_REST_Request( array( 'q' => '177013', 'source' => 'gallery', 'page' => 1 ) )
		);

		if ( ! $response instanceof WP_Error ) {
			throw new RuntimeException( 'kapalı kaynak hata döndürmeli' );
		}
		if ( 400 !== (int) ( $response->get_error_data()['status'] ?? 0 ) ) {
			throw new RuntimeException( 'durum: ' . var_export( $response->get_error_data(), true ) );
		}
	}
);

step(
	'GET /admin/manga/search?source=gallery — numara ile',
	static function (): void {
		animeh_http_reset();
		update_option( 'animeh_gallery_source', array( 'enabled' => true, 'key' => '' ), false );
		delete_transient( 'animeh_gallery_cdn' );

		animeh_http_reply( '/api/v2/cdn', 200, array( 'https://cdn1.test' ) );
		animeh_http_reply(
			'/api/v2/galleries/177013',
			200,
			array(
				'id'        => 177013,
				'media_id'  => '987654',
				'title'     => array( 'english' => 'Example', 'pretty' => 'Example' ),
				'num_pages' => 2,
				'tags'      => array(
					array( 'type' => 'artist', 'name' => 'Bir Çizer' ),
					array( 'type' => 'tag', 'name' => 'Bir Etiket' ),
				),
				'images'    => array(
					'cover' => array( 't' => 'j', 'w' => 350, 'h' => 500 ),
					'pages' => array(
						array( 't' => 'j', 'w' => 1200, 'h' => 1700 ),
						array( 't' => 'w', 'w' => 1200, 'h' => 1700 ),
					),
				),
			)
		);

		$response = ( new MangaController() )->search(
			new WP_REST_Request( array( 'q' => '177013', 'source' => 'gallery', 'page' => 1 ) )
		);

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}

		$items = $response->get_data()['items'];
		if ( array() === $items ) {
			throw new RuntimeException( 'numara aranınca sonuç gelmedi: ' . implode( ' , ', animeh_http_log() ) );
		}
		if ( 177013 !== (int) $items[0]['id'] ) {
			throw new RuntimeException( 'id: ' . var_export( $items[0]['id'], true ) );
		}
	}
);

step(
	'GET /admin/manga/search?source=gallery — isimle sorulunca ne istediğini söylüyor',
	static function (): void {
		animeh_http_reset();

		$response = ( new MangaController() )->search(
			new WP_REST_Request( array( 'q' => 'bir isim', 'source' => 'gallery', 'page' => 1 ) )
		);

		if ( ! $response instanceof WP_Error ) {
			throw new RuntimeException( 'numara olmayan sorgu hata döndürmeli' );
		}
		if ( 400 !== (int) ( $response->get_error_data()['status'] ?? 0 ) ) {
			throw new RuntimeException( 'durum: ' . var_export( $response->get_error_data(), true ) );
		}
		if ( array() !== animeh_http_log() ) {
			throw new RuntimeException( 'kaynağa boşuna gidildi: ' . implode( ' , ', animeh_http_log() ) );
		}
	}
);

step(
	'GET /admin/manga/search?source=gallery — adres yapıştırılınca',
	static function (): void {
		animeh_http_reset();
		animeh_http_reply( '/api/v2/cdn', 200, array( 'https://cdn1.test' ) );
		animeh_http_reply(
			'/api/v2/galleries/177013',
			200,
			array( 'id' => 177013, 'media_id' => '9', 'title' => array( 'pretty' => 'Example' ), 'images' => array() )
		);

		$response = ( new MangaController() )->search(
			new WP_REST_Request( array( 'q' => 'https://nhentai.net/g/177013/', 'source' => 'gallery', 'page' => 1 ) )
		);

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}
		if ( array() === $response->get_data()['items'] ) {
			throw new RuntimeException( 'adresten numara çıkarılamadı' );
		}
	}
);

step(
	'POST /admin/manga/import — galeriden',
	static function (): void {
		$response = ( new MangaController() )->import(
			new WP_REST_Request( array( 'id' => 177013, 'source' => 'gallery', 'with_pages' => true ) )
		);

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}
		if ( ( $response->get_data()['work_id'] ?? 0 ) <= 0 ) {
			throw new RuntimeException( 'work_id yok: ' . var_export( $response->get_data(), true ) );
		}
	}
);

step(
	'GET /chapters/{id}/pages',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array(
			'works'    => array( animeh_work_row( array( 'kind' => 'manga' ) ) ),
			'episodes' => array( animeh_episode_row( array( 'number' => '10.50' ) ) ),
		);

		$response = ( new MangaController() )->pages( new WP_REST_Request( array( 'id' => 1 ) ) );

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}

		$wpdb->rows = array();
	}
);

step(
	'GET /chapters/{id}/pages — taslak bölüm 404',
	static function () use ( $wpdb ): void {
		foreach ( array( array( 'published' => 0 ), array() ) as $index => $episode ) {
			$wpdb->rows = array(
				'works'    => array( animeh_work_row( array( 'kind' => 'manga', 'published' => 0 === $index ? 1 : 0 ) ) ),
				'episodes' => array( animeh_episode_row( $episode ) ),
			);

			$response = ( new MangaController() )->pages( new WP_REST_Request( array( 'id' => 1 ) ) );

			if ( ! $response instanceof WP_Error || 404 !== ( $response->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( 'taslak ' . ( 0 === $index ? 'bölüm' : 'eser' ) . ' açıldı' );
			}
		}

		$wpdb->rows = array();
	}
);

step(
	'/wp/v2/users dışarıya kapalı',
	static function (): void {
		$routes = \Animeh\Rest\UserPrivacy::filter_endpoints(
			array(
				'/wp/v2/posts'                  => array(),
				'/wp/v2/users'                  => array(),
				'/wp/v2/users/(?P<id>[\d]+)'    => array(),
				'/wp/v2/users/me'               => array(),
			)
		);

		if ( array( '/wp/v2/posts' ) !== array_keys( $routes ) ) {
			throw new RuntimeException( 'kalan rotalar: ' . implode( ', ', array_keys( $routes ) ) );
		}

		$oembed = \Animeh\Rest\UserPrivacy::filter_oembed( array( 'title' => 'x', 'author_name' => 'admin', 'author_url' => 'u' ) );
		if ( array( 'title' => 'x' ) !== $oembed ) {
			throw new RuntimeException( 'oEmbed yazar adını taşıyor' );
		}
	}
);

/* ── AnimehTok ───────────────────────────────────────────────────────── */

echo "\nAnimehTok\n";

/**
 * One short-video row, as the table holds it.
 *
 * @param array<string, mixed> $overrides Columns to change.
 * @return array<string, mixed>
 */
function animeh_short_row( array $overrides = array() ): array {
	return array_merge(
		array(
			'id'            => 5,
			'user_id'       => 7,
			'slug'          => 'dans-7',
			'description'   => 'Bu bir #anime klibi #dans',
			'storage_key'   => 'animehtok/kullanici7-7/dans-7.mp4',
			'thumb_key'     => 'animehtok/kullanici7-7/dans-7-kapak.jpg',
			'sound_id'      => 3,
			'duration_ms'   => 14000,
			'width'         => 1080,
			'height'        => 1920,
			'size_bytes'    => 4200000,
			'mime'          => 'video/mp4',
			'published'     => 1,
			'adult'         => 0,
			'view_count'    => 120,
			'like_count'    => 9,
			'comment_count' => 2,
			'save_count'    => 1,
			'created_at'    => '2026-09-01 10:00:00',
		),
		$overrides
	);
}

step(
	'GET /shorts/feed',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array( 'shorts' => array( animeh_short_row() ) );

		$response = ( new ShortsController() )->feed(
			new WP_REST_Request( array( 'tab' => 'foryou', 'per_page' => 10, 'offset' => 0 ) )
		);

		$items = $response->get_data()['items'] ?? array();
		if ( array() === $items ) {
			throw new RuntimeException( 'akış boş döndü' );
		}

		// Every field the feed screen reads has to be in the payload, because
		// each one has a default on the Kotlin side and a missing key is a
		// silent zero rather than an error.
		foreach ( array( 'id', 'description', 'video_url', 'creator', 'sound', 'liked', 'saved', 'like_count' ) as $field ) {
			if ( ! array_key_exists( $field, $items[0] ) ) {
				throw new RuntimeException( 'eksik alan: ' . $field );
			}
		}

		$wpdb->rows = array();
	}
);

step(
	'GET /shorts/feed?tab=following — çıkış yapmışken boş',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array( 'shorts' => array( animeh_short_row() ) );

		$response = ( new ShortsController() )->feed(
			new WP_REST_Request( array( 'tab' => 'following', 'per_page' => 10, 'offset' => 0 ) )
		);

		// Nobody is signed in, so there is nobody being followed. An empty
		// list is the honest answer; the whole catalogue would not be.
		if ( array() !== ( $response->get_data()['items'] ?? array() ) ) {
			throw new RuntimeException( 'takip akışı çıkış yapmışken dolu döndü' );
		}

		$wpdb->rows = array();
	}
);

step(
	'gizlilik matrisi — hiçbir liste süzgeçsiz videoyu getirmiyor',
	static function () use ( $wpdb ): void {
		$repo = new ShortsRepository();

		$listings = array(
			'for_you'       => static fn() => $repo->for_you( 5, 10, 0 ),
			'following'     => static fn() => $repo->following_feed( 5, 10, 0 ),
			'by_user'       => static fn() => $repo->by_user( 7, 10, 0, false, 5 ),
			'by_tag'        => static fn() => $repo->by_tag( 'anime', 10, 0, 5 ),
			'search'        => static fn() => $repo->search( 'klip', 10, 0, 5 ),
			'explore'       => static fn() => $repo->explore( 10, 0, 5 ),
		);

		foreach ( $listings as $name => $run ) {
			$wpdb->queries = array();
			$wpdb->rows    = array( 'shorts' => array() );

			try {
				$run();
			} catch ( Throwable $e ) {
				// A missing fake row is fine; the SQL is what is being read.
			}

			$sql = implode( "\n", array_map( 'strval', $wpdb->queries ) );

			if ( ! str_contains( $sql, 'privacy' ) ) {
				throw new RuntimeException( "{$name} sorgusunda gizlilik koşulu yok" );
			}
		}

		$wpdb->queries = array();
		$repo->tag_summary( 'anime', 5 );
		$repo->trending_tags( 20, 5 );
		$repo->search_tags( 'ani', 20, 5 );

		$sql = implode( "\n", array_map( 'strval', $wpdb->queries ) );
		if ( ! str_contains( $sql, 'privacy' ) ) {
			throw new RuntimeException( 'etiket sayaçlarında gizlilik koşulu yok' );
		}

		$wpdb->queries = array();
		$wpdb->rows    = array( 'shorts' => array() );
	}
);

step(
	'gizlilik matrisi — private video sahibinden başkasına 404',
	static function () use ( $wpdb ): void {
		$repo = new ShortsRepository();
		$row  = animeh_short_row(
			array(
				'user_id'   => 7,
				'privacy'   => 'private',
				'publish_at' => null,
			)
		);

		$wpdb->rows = array( 'shorts' => array( $row ) );
		if ( null !== $repo->find( 5, 0 ) ) {
			throw new RuntimeException( 'çıkış yapmış ziyaretçi private videoyu gördü' );
		}

		$wpdb->rows = array( 'shorts' => array( $row ) );
		if ( null !== $repo->find( 5, 3 ) ) {
			throw new RuntimeException( 'başka kullanıcı private videoyu gördü' );
		}

		$wpdb->rows = array( 'shorts' => array( $row ) );
		if ( null === $repo->find( 5, 7 ) ) {
			throw new RuntimeException( 'sahibi kendi private videosunu göremedi' );
		}

		// followers: the fake follows table answers nothing, so a stranger
		// must not see it; the owner still must.
		$followers = animeh_short_row( array( 'user_id' => 7, 'privacy' => 'followers', 'publish_at' => null ) );
		$wpdb->rows = array( 'shorts' => array( $followers ) );
		if ( null !== $repo->find( 5, 3 ) ) {
			throw new RuntimeException( 'takip etmeyen followers videosunu gördü' );
		}

		// Scheduled: not before its time, not even to the owner? — the owner
		// may preview it, nobody else may.
		$later = animeh_short_row( array( 'user_id' => 7, 'privacy' => 'public', 'publish_at' => gmdate( 'Y-m-d H:i:s', time() + 3600 ) ) );
		$wpdb->rows = array( 'shorts' => array( $later ) );
		if ( null !== $repo->find( 5, 3 ) ) {
			throw new RuntimeException( 'zamanlanmış video vaktinden önce başkasına göründü' );
		}

		$wpdb->rows = array();
	}
);

step(
	'GET /shorts/{id}',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array( 'shorts' => array( animeh_short_row() ) );

		$response = ( new ShortsController() )->show( new WP_REST_Request( array( 'id' => 5 ) ) );

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}

		$data = $response->get_data();
		foreach ( array( 'id', 'slug', 'video_url', 'cover_url', 'creator', 'like_count', 'pinned', 'pinned_at' ) as $field ) {
			if ( ! array_key_exists( $field, $data ) ) {
				throw new RuntimeException( 'eksik alan: ' . $field );
			}
		}

		$wpdb->rows = array();
	}
);

step(
	'GET /shorts/{id} — yoksa 404',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array();

		$response = ( new ShortsController() )->show( new WP_REST_Request( array( 'id' => 404 ) ) );

		if ( ! $response instanceof WP_Error || 404 !== ( $response->get_error_data()['status'] ?? 0 ) ) {
			throw new RuntimeException( '404 beklenirdi' );
		}
	}
);

step(
	'GET /shorts/tags/{tag}',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array( 'shorts' => array( animeh_short_row() ) );

		$response = ( new ShortsController() )->tag_page(
			new WP_REST_Request( array( 'tag' => 'anime', 'per_page' => 21, 'offset' => 0 ) )
		);

		$data = $response->get_data();
		foreach ( array( 'tag', 'key', 'count', 'items' ) as $field ) {
			if ( ! array_key_exists( $field, $data ) ) {
				throw new RuntimeException( 'eksik alan: ' . $field );
			}
		}

		$wpdb->rows = array();
	}
);

step(
	'GET /shorts/sounds/{id}',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array(
			'short_sounds' => array(
				array(
					'id'              => 3,
					'title'           => 'Orijinal ses',
					'author'          => 'Kullanıcı 7',
					'origin_short_id' => 5,
					'created_by'      => 7,
					'use_count'       => 1,
					'created_at'      => '2026-09-01 10:00:00',
				),
			),
			'shorts'       => array( animeh_short_row() ),
		);

		$response = ( new ShortsController() )->sound_page(
			new WP_REST_Request( array( 'id' => 3, 'per_page' => 21, 'offset' => 0 ) )
		);

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}

		if ( ( $response->get_data()['sound']['id'] ?? 0 ) !== 3 ) {
			throw new RuntimeException( 'ses bloğu yok' );
		}

		$wpdb->rows = array();
	}
);

step(
	'GET /shorts/users/{id}',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array( 'shorts' => array( animeh_short_row() ) );

		$response = ( new ShortsController() )->creator(
			new WP_REST_Request( array( 'id' => 7, 'per_page' => 21, 'offset' => 0 ) )
		);

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}

		foreach ( array( 'creator', 'stats', 'following', 'is_self', 'items' ) as $field ) {
			if ( ! array_key_exists( $field, $response->get_data() ) ) {
				throw new RuntimeException( 'eksik alan: ' . $field );
			}
		}

		$wpdb->rows = array();
	}
);

step(
	'GET /shorts/{id}/comments',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array(
			'shorts'         => array( animeh_short_row() ),
			'short_comments' => array(
				array(
					'id'          => 11,
					'short_id'    => 5,
					'user_id'     => 9,
					'parent_id'   => 0,
					'body'        => 'çok iyi',
					'like_count'  => 2,
					'reply_count' => 0,
					'created_at'  => '2026-09-01 11:00:00',
				),
			),
		);

		$response = ( new ShortsController() )->comments(
			new WP_REST_Request( array( 'id' => 5, 'parent' => 0, 'per_page' => 20, 'offset' => 0 ) )
		);

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}

		$items = $response->get_data()['items'] ?? array();
		if ( array() === $items || ! array_key_exists( 'author', $items[0] ) ) {
			throw new RuntimeException( 'yorum yazarı yok' );
		}

		$wpdb->rows = array();
	}
);

step(
	'GET /shorts/search',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array( 'shorts' => array( animeh_short_row() ) );

		$response = ( new ShortsController() )->search( new WP_REST_Request( array( 'q' => 'anime' ) ) );

		foreach ( array( 'videos', 'tags', 'sounds', 'creators' ) as $field ) {
			if ( ! array_key_exists( $field, $response->get_data() ) ) {
				throw new RuntimeException( 'eksik alan: ' . $field );
			}
		}

		$wpdb->rows = array();
	}
);

step(
	'akış sayfası sabit sayıda sorgu yapıyor',
	static function () use ( $wpdb ): void {
		$controller = new ShortsController();

		// The same page, once with one video and once with eight. A loop that
		// queries per video grows with the second number; a batched one does
		// not. This is the check, not the absolute count: what matters is that
		// adding videos to a page does not add round trips.
		$counts = array();

		foreach ( array( 1, 8 ) as $size ) {
			$rows = array();
			for ( $i = 0; $i < $size; $i++ ) {
				$rows[] = animeh_short_row(
					array(
						'id'       => 100 + $i,
						'user_id'  => 7 + $i,
						'slug'     => 'v' . $i,
						'sound_id' => 3 + $i,
					)
				);
			}

			$wpdb->rows    = array( 'shorts' => $rows );
			$wpdb->queries = array();

			$controller->feed(
				new WP_REST_Request( array( 'tab' => 'foryou', 'per_page' => 10, 'offset' => 0 ) )
			);

			$counts[ $size ] = count( $wpdb->queries );
		}

		$wpdb->rows = array();

		// A little slack: the fixture hands the same rows back for every query,
		// so a couple of lookups shift with the data. Anything approaching one
		// query per video is the shape this test exists to catch — the feed
		// used to run five.
		$growth = $counts[8] - $counts[1];

		if ( $growth > 3 ) {
			throw new RuntimeException(
				"video başına sorgu ekleniyor: 1 video {$counts[1]}, 8 video {$counts[8]}"
			);
		}
	}
);

step(
	'AnimehTok hiçbir şekilde geçmişe ya da puana dokunmuyor',
	static function () use ( $wpdb ): void {
		$wpdb->rows    = array( 'shorts' => array( animeh_short_row() ) );
		$wpdb->queries = array();
		$wpdb->writes  = array();

		$controller = new ShortsController();
		$controller->feed( new WP_REST_Request( array( 'tab' => 'foryou', 'per_page' => 10, 'offset' => 0 ) ) );
		$controller->view( new WP_REST_Request( array( 'id' => 5 ) ) );
		$controller->show( new WP_REST_Request( array( 'id' => 5 ) ) );

		// This is the promise the whole feature is built on: scrolling shorts
		// earns nothing and counts toward nothing. A chapter became an episode
		// row once and quietly inflated every "watched" number; this is the
		// check that keeps the same thing from happening again.
		$forbidden = array( 'animeh_history', 'animeh_points', 'animeh_user_lists' );

		foreach ( $wpdb->queries as $sql ) {
			foreach ( $forbidden as $table ) {
				if ( str_contains( (string) $sql, $table ) ) {
					throw new RuntimeException( 'AnimehTok ' . $table . " tablosuna dokundu:\n" . $sql );
				}
			}
		}

		foreach ( $wpdb->writes as $write ) {
			foreach ( $forbidden as $table ) {
				if ( str_contains( (string) ( $write[1] ?? '' ), $table ) ) {
					throw new RuntimeException( 'AnimehTok ' . $table . ' tablosuna yazdı' );
				}
			}
		}

		$wpdb->rows = array();
	}
);

step(
	'ekrana yerleşme tercihi akışa geçiyor',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array( 'shorts' => array( animeh_short_row( array( 'fit_mode' => 'fill' ) ) ) );

		$items = ( new ShortsController() )->feed(
			new WP_REST_Request( array( 'tab' => 'foryou', 'per_page' => 10, 'offset' => 0 ) )
		)->get_data()['items'] ?? array();

		// Without this key the app falls back to its own default and a video
		// the uploader asked to fill the screen quietly stops filling it.
		if ( 'fill' !== ( $items[0]['fit_mode'] ?? null ) ) {
			throw new RuntimeException( 'fit_mode akışa geçmedi' );
		}

		$wpdb->rows = array();
	}
);

step(
	'tanımadığı yerleşme tercihi hiçbir şeyi kırpmıyor',
	static function () use ( $wpdb ): void {
		// Two cases in one, because they are the same case: a row written
		// before the column existed reads as '', and a value nobody recognises
		// could be anything. Both have to land on the mode that cuts nothing —
		// guessing 'fill' here is how half a picture goes missing.
		foreach ( array( '', 'zoom', 'crop', 'FILL' ) as $stored ) {
			$wpdb->rows = array( 'shorts' => array( animeh_short_row( array( 'fit_mode' => $stored ) ) ) );

			$items = ( new ShortsController() )->feed(
				new WP_REST_Request( array( 'tab' => 'foryou', 'per_page' => 10, 'offset' => 0 ) )
			)->get_data()['items'] ?? array();

			if ( 'original' !== ( $items[0]['fit_mode'] ?? null ) ) {
				throw new RuntimeException( "'" . $stored . "' kırpan bir moda düştü" );
			}
		}

		$wpdb->rows = array();
	}
);

step(
	'etiket yolu Türkçe harfi yolda kaybetmiyor',
	static function (): void {
		// The fault this replaces, in one line: `#keşfet` opened a page headed
		// `#kefet` with nothing on it, because `sanitize_text_field()` deletes
		// every `%XX` it finds and `ş` in a path is `%C5%9F`. The check is on
		// the route rather than on the helper, because the helper was always
		// going to be right — what mattered was which callback the route used.
		$options = $GLOBALS['__route_options']['/shorts/tags/(?P<tag>[^/]+)'] ?? array();
		$sanitize = $options['args']['tag']['sanitize_callback'] ?? null;

		if ( ! is_callable( $sanitize ) ) {
			throw new RuntimeException( 'etiket için sanitize_callback yok' );
		}

		foreach ( array( 'keşfet', 'ke%C5%9Ffet', 'ke%25C5%259Ffet' ) as $spelling ) {
			$cleaned = (string) call_user_func( $sanitize, $spelling );

			if ( 'keşfet' !== $cleaned ) {
				throw new RuntimeException( "'" . $spelling . "' → '" . $cleaned . "'" );
			}
		}
	}
);

step(
	'profil bağlantısı yalnızca http ve https kabul ediyor',
	static function (): void {
		// A profile link is shown to strangers and tapped by some of them, so
		// a scheme that runs something instead of opening a page is the whole
		// risk this field carries.
		foreach ( array( 'javascript:alert(1)', 'JavaScript:alert(1)', 'intent://x', 'data:text/html,x', 'ftp://a.b' ) as $bad ) {
			if ( '' !== ShortsController::safe_link( $bad ) ) {
				throw new RuntimeException( 'geçmemeliydi: ' . $bad );
			}
		}

		// And what people actually type: a bare domain is a URL they meant.
		$want = array(
			'animeh.app'           => 'https://animeh.app',
			'https://animeh.app/x' => 'https://animeh.app/x',
			'   '                  => '',
		);

		foreach ( $want as $typed => $stored ) {
			$got = ShortsController::safe_link( (string) $typed );

			if ( $stored !== $got ) {
				throw new RuntimeException( "'" . $typed . "' → '" . $got . "'" );
			}
		}
	}
);

step(
	'çan yalnızca başkalarının yaptıklarını gösteriyor',
	static function () use ( $wpdb ): void {
		// Derived from the follow, like and comment tables rather than stored,
		// so the one thing to prove is that your own actions stay out of it:
		// nobody needs telling they liked their own video.
		$wpdb->queries      = array();
		$GLOBALS['__viewer'] = 7;

		( new ShortsController() )->notifications();

		$GLOBALS['__viewer'] = 0;

		$asked = implode( "\n", array_map( 'strval', $wpdb->queries ) );

		foreach ( array( 'animeh_short_follows', 'animeh_short_likes', 'animeh_short_comments' ) as $table ) {
			if ( ! str_contains( $asked, $table ) ) {
				throw new RuntimeException( 'sorulmayan tablo: ' . $table );
			}
		}

		if ( ! str_contains( $asked, '<>' ) ) {
			throw new RuntimeException( 'kendi eylemleri dışarıda bırakılmıyor' );
		}
	}
);

step(
	'beğeni bildirimi istekten çıkmadan kuyruğa yazılıyor',
	static function () use ( $wpdb ): void {
		// The request used to wait on Firebase. Now it writes a row and the
		// drain after the response sends it: no HTTP inside the request at all.
		$wpdb->rows   = array( 'shorts' => array( animeh_short_row( array( 'id' => 5, 'user_id' => 9 ) ) ) );
		$wpdb->writes = array();
		animeh_http_reset();
		$GLOBALS['__viewer'] = 7;

		( new ShortsController() )->like( new WP_REST_Request( array( 'id' => 5 ) ) );

		$GLOBALS['__viewer'] = 0;

		$queued = array();
		foreach ( $wpdb->writes as $write ) {
			if ( str_contains( (string) ( $write[1] ?? '' ), 'notify_queue' ) ) {
				$queued[] = $write;
			}
		}

		if ( array() === $queued ) {
			throw new RuntimeException( 'beğeni kuyruğa yazılmadı' );
		}

		if ( 9 !== (int) ( $queued[0][2]['to_user'] ?? 0 ) ) {
			throw new RuntimeException( 'bildirim videonun sahibine yazılmadı' );
		}

		if ( array() !== $GLOBALS['__http_log'] ) {
			throw new RuntimeException( 'istek içinde ağa çıkıldı' );
		}

		$wpdb->rows = array();
	}
);

echo "\nDepolamaya ulaşamamak\n";

step(
	'çözülemeyen adres yeniden deneniyor',
	static function (): void {
		// The live failure: `cURL error 28: Resolving timed out after 10002
		// milliseconds` on POST /shorts/uploads. The name of the bucket could
		// not be resolved, so the request never reached anybody — and an
		// upload four taps in died on a resolver having a bad ten seconds.
		animeh_http_reset();
		animeh_http_fail( 'backblazeb2.com', 'cURL error 28: Resolving timed out after 10002 milliseconds' );

		$GLOBALS['__options']['animeh_storage'] = array(
			'region'   => 'us-west-004',
			'bucket'   => 'animeh-media',
			'endpoint' => 's3.us-west-004.backblazeb2.com',
			'key_id'   => 'k',
			'secret'   => 's',
		);

		$settings = StorageSettings::load();
		$result   = ( new B2Client( $settings ) )->create_multipart_upload( 'animehtok/a/b.mp4', 1024, 'video/mp4' );

		if ( ! is_wp_error( $result ) ) {
			throw new RuntimeException( 'hata bekleniyordu' );
		}

		$tries = count( $GLOBALS['__http_log'] );
		if ( $tries < 2 ) {
			throw new RuntimeException( 'yeniden denenmedi: ' . $tries . ' istek' );
		}

		// And the message says whose problem it is, because "storage
		// unreachable" reads as a bad key and this is not one.
		if ( ! str_contains( (string) $result->get_error_message(), 'DNS' ) ) {
			throw new RuntimeException( 'sebep söylenmiyor: ' . $result->get_error_message() );
		}

		animeh_http_reset();
		unset( $GLOBALS['__options']['animeh_storage'] );
	}
);

step(
	'cevap verdikten sonra düşen istek yeniden denenmiyor',
	static function (): void {
		// The distinction the retry rests on. A request that never left cannot
		// have created anything, so sending it again is free; one that timed
		// out *waiting for a reply* may well have arrived, and asking twice
		// would start two multipart uploads for one video.
		animeh_http_reset();
		animeh_http_fail( 'backblazeb2.com', 'cURL error 28: Operation timed out after 30001 milliseconds with 0 bytes received' );

		$GLOBALS['__options']['animeh_storage'] = array(
			'region'   => 'us-west-004',
			'bucket'   => 'animeh-media',
			'endpoint' => 's3.us-west-004.backblazeb2.com',
			'key_id'   => 'k',
			'secret'   => 's',
		);

		( new B2Client( StorageSettings::load() ) )->create_multipart_upload( 'animehtok/a/b.mp4', 1024, 'video/mp4' );

		$tries = count( $GLOBALS['__http_log'] );
		if ( 1 !== $tries ) {
			throw new RuntimeException( 'bir kereden fazla denendi: ' . $tries );
		}

		animeh_http_reset();
		unset( $GLOBALS['__options']['animeh_storage'] );
	}
);

echo "\nUygulama tanıtım sayfası\n";

step(
	'yayında olmayan sayfa hiçbir şey çizmiyor',
	static function (): void {
		unset( $GLOBALS['__options'][ AppPage::OPTION ] );

		if ( AppPage::settings()['enabled'] ) {
			throw new RuntimeException( 'kurulur kurulmaz yayında' );
		}
	}
);

step(
	'indirme adresi yalnızca http ve https kabul ediyor',
	static function (): void {
		// This field is operator-editable and its value becomes an href on a
		// public page, so a `javascript:` paste is stored XSS. Falling back to
		// the built-in address is the safe failure: the page still has a
		// working download button.
		$fallback = AppPage::settings()['download'];

		foreach ( array( 'javascript:alert(1)', 'ftp://example.com/a.apk', 'data:text/html,x', '   ' ) as $bad ) {
			$saved = AppPage::save( array( 'enabled' => true, 'download' => $bad ) );

			if ( $saved['download'] !== $fallback ) {
				throw new RuntimeException( 'geçmemesi gereken adres geçti: ' . $bad );
			}
		}

		$saved = AppPage::save( array( 'enabled' => true, 'download' => 'https://example.com/animeh.apk' ) );

		if ( 'https://example.com/animeh.apk' !== $saved['download'] ) {
			throw new RuntimeException( 'geçerli adres tutulmadı: ' . $saved['download'] );
		}
	}
);

step(
	'geçersiz iletişim adresi kaydedilmiyor',
	static function (): void {
		// `javascript:a@b.com` is here for a reason that is not the obvious
		// one: WordPress's sanitiser deletes the colon rather than refusing,
		// so without the equality check it would be stored as
		// `javascripta@b.com` — well-formed, saved, and read by nobody.
		foreach ( array( 'javascript:a@b.com', 'bozuk', '@yok.com', 'a@b', 'a b@c.com' ) as $bad ) {
			$saved = AppPage::save( array( 'enabled' => true, 'contact' => $bad ) );

			if ( '' !== $saved['contact'] ) {
				throw new RuntimeException( 'geçmemesi gereken adres geçti: ' . $bad . ' → ' . $saved['contact'] );
			}
		}

		$saved = AppPage::save( array( 'enabled' => true, 'contact' => 'destek@animeh.app' ) );

		if ( 'destek@animeh.app' !== $saved['contact'] ) {
			throw new RuntimeException( 'geçerli adres tutulmadı: ' . $saved['contact'] );
		}

		unset( $GLOBALS['__options'][ AppPage::OPTION ] );
	}
);

step(
	'kapalı sayfa hiçbir yönlendirme kuralı kurmuyor',
	static function (): void {
		// The one that got away. A rule that matches and then declines to
		// draw leaves WordPress with a query naming no post, and WordPress
		// draws the front page for that — so the address answered 200 with
		// the site's home page on it, which reads as broken rather than
		// absent.
		animeh_rewrites_reset();
		unset( $GLOBALS['__options'][ AppPage::OPTION ] );

		AppPage::add_rewrite();

		if ( array() !== $GLOBALS['__rewrites'] ) {
			throw new RuntimeException( 'kapalıyken kural kuruldu: ' . implode( ', ', array_keys( $GLOBALS['__rewrites'] ) ) );
		}
	}
);

step(
	'açık sayfa kuralı kuruyor ve bir kez yeniliyor',
	static function (): void {
		animeh_rewrites_reset();
		AppPage::save( array( 'enabled' => true ) );

		if ( array() === $GLOBALS['__rewrites'] ) {
			throw new RuntimeException( 'kaydetmek kuralı kurmadı' );
		}

		// Saving has to leave the stored rule set carrying the rule. The rule
		// set is built during `init` from the setting as it was *before* the
		// save, so flushing without adding it first would store a set without
		// it — and the page would keep 404ing until the next page load.
		$stored = $GLOBALS['__options']['rewrite_rules'] ?? array();

		if ( array() === $stored ) {
			throw new RuntimeException( 'kaydetmek kuralları yenilemedi' );
		}

		if ( array_keys( $stored ) !== array_keys( $GLOBALS['__rewrites'] ) ) {
			throw new RuntimeException( 'yenilenen küme kuralı taşımıyor' );
		}

		if ( ! AppPage::rule_live() ) {
			throw new RuntimeException( 'kural canlı görünmüyor' );
		}

		animeh_rewrites_reset();
		unset( $GLOBALS['__options'][ AppPage::OPTION ] );
	}
);

/* ── Pages stuck to an episode that is not a manga chapter ─────────── */

step(
	'anime bölümüne yapışmış sayfalar sayılmıyor',
	static function (): void {
		$anime = CatalogController::episode_payload( animeh_episode_row( array( 'work_kind' => 'anime', 'page_count' => 6 ) ) );
		if ( 0 !== $anime['page_count'] ) {
			throw new RuntimeException( 'anime bölümü sayfa sayısıyla gitti: ' . $anime['page_count'] );
		}

		$manga = CatalogController::episode_payload( animeh_episode_row( array( 'work_kind' => 'manga', 'page_count' => 6 ) ) );
		if ( 6 !== $manga['page_count'] ) {
			throw new RuntimeException( 'manga bölümünün sayfaları kayboldu' );
		}

		$history = CatalogController::history_payload(
			array(
				'work_id'          => 2,
				'work_kind'        => 'anime',
				'episode_id'       => 13,
				'page_count'       => 2,
				'position_seconds' => 300,
				'duration_seconds' => 1440,
				'completed'        => 0,
				'updated_at'       => '2026-10-11 10:00:00',
			)
		);
		if ( 0 !== $history['page_count'] ) {
			throw new RuntimeException( 'devam et satırı sayfa sayısıyla gitti' );
		}
	}
);

/* ── AnimehTok: slug, repost, indirme, engelleme (B3–B5) ───────────── */

echo "\nAnimehTok sosyal uçları\n";

step(
	'slug ile video bulunuyor, bilinmeyen slug 404',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array( 'shorts' => array( animeh_short_row() ) );

		$controller = new ShortsSocialController();
		$response   = $controller->by_slug( new WP_REST_Request( array( 'slug' => 'dans-7' ) ) );

		if ( $response instanceof WP_Error ) {
			throw new RuntimeException( $response->get_error_code() . ': ' . $response->get_error_message() );
		}

		$data = $response->get_data();

		if ( 5 !== (int) $data['id'] || 'dans-7' !== (string) $data['slug'] ) {
			throw new RuntimeException( 'slug yanıtı yanlış videoyu döndürdü' );
		}

		if ( ! array_key_exists( 'pinned', $data ) || ! array_key_exists( 'pinned_at', $data )
			|| false !== $data['pinned'] || null !== $data['pinned_at'] ) {
			throw new RuntimeException( 'sabitleme alanları yanıtta yok' );
		}

		$wpdb->rows = array();
		$missing    = $controller->by_slug( new WP_REST_Request( array( 'slug' => 'yok-boyle' ) ) );

		if ( ! $missing instanceof WP_Error || 404 !== (int) ( $missing->get_error_data()['status'] ?? 0 ) ) {
			throw new RuntimeException( 'bilinmeyen slug 404 vermedi' );
		}
	}
);

step(
	'repost ekliyor, yazamayınca eklemiyor, geri alıyor',
	static function () use ( $wpdb ): void {
		$wpdb->rows   = array();
		$wpdb->writes = array();

		$repo = new ShortsRepository();

		if ( ! $repo->repost( 5, 9 ) ) {
			throw new RuntimeException( 'repost eklenmedi' );
		}

		$last = end( $wpdb->writes );
		if ( ! is_array( $last ) || 'insert' !== $last[0] || ShortsSchema::reposts() !== $last[1]
			|| 5 !== (int) $last[2]['short_id'] || 9 !== (int) $last[2]['user_id'] ) {
			throw new RuntimeException( 'repost satırı yanlış yazıldı' );
		}

		$wpdb->fail_insert = 'Duplicate entry';
		if ( $repo->repost( 5, 9 ) ) {
			throw new RuntimeException( 'yinelenen repost eklendi sayıldı' );
		}
		$wpdb->fail_insert = '';

		if ( ! $repo->unrepost( 5, 9 ) ) {
			throw new RuntimeException( 'repost geri alınamadı' );
		}
	}
);

step(
	'indirme kapalıysa 403, depo yoksa 503, açıksa imzalı adres',
	static function () use ( $wpdb ): void {
		$controller = new ShortsController();

		$wpdb->rows = array( 'shorts' => array( animeh_short_row( array( 'allow_download' => 0 ) ) ) );
		$off        = $controller->download( new WP_REST_Request( array( 'id' => 5 ) ) );

		if ( ! $off instanceof WP_Error || 403 !== (int) ( $off->get_error_data()['status'] ?? 0 ) ) {
			throw new RuntimeException( 'kapalı indirme 403 vermedi' );
		}

		$wpdb->rows = array( 'shorts' => array( animeh_short_row( array( 'allow_download' => 1 ) ) ) );
		unset( $GLOBALS['__options']['animeh_storage'] );

		$bare = $controller->download( new WP_REST_Request( array( 'id' => 5 ) ) );

		if ( ! $bare instanceof WP_Error || 503 !== (int) ( $bare->get_error_data()['status'] ?? 0 ) ) {
			throw new RuntimeException( 'depo yokken indirme 503 vermedi' );
		}

		$GLOBALS['__options']['animeh_storage'] = array(
			'region'   => 'us-west-004',
			'bucket'   => 'animeh-media',
			'endpoint' => 's3.us-west-004.backblazeb2.com',
			'key_id'   => 'k',
			'secret'   => 's',
		);

		$ok = $controller->download( new WP_REST_Request( array( 'id' => 5 ) ) );

		if ( $ok instanceof WP_Error ) {
			throw new RuntimeException( $ok->get_error_code() . ': ' . $ok->get_error_message() );
		}

		$data = $ok->get_data();

		if ( '' === (string) ( $data['url'] ?? '' ) || 'animeh-5.mp4' !== (string) ( $data['filename'] ?? '' ) ) {
			throw new RuntimeException( 'indirme yanıtı adres ya da dosya adı taşımıyor' );
		}

		unset( $GLOBALS['__options']['animeh_storage'] );
	}
);

step(
	'engelleme iki yönlü: gizlilik, liste, yorum ve takip',
	static function () use ( $wpdb ): void {
		$repo = new ShortsRepository();

		$signed_in = $repo->visible_sql( 3 );
		$anonymous = $repo->visible_sql( 0 );

		if ( 2 !== substr_count( $signed_in, ShortsSchema::follows() ) ) {
			throw new RuntimeException( 'arkadaş koşulu iki yönlü takip değil' );
		}
		if ( false !== strpos( $anonymous, 'NOT IN' ) ) {
			throw new RuntimeException( 'çıkış yapmış izleyiciye blok filtresi eklendi' );
		}
		if ( false === strpos( $signed_in, ShortsSchema::blocks() ) ) {
			throw new RuntimeException( 'giriş yapmış izleyiciye blok filtresi eklenmedi' );
		}

		// Block writes the row and drops the follow in both directions.
		$wpdb->rows   = array();
		$wpdb->writes = array();

		if ( ! $repo->block( 3, 7 ) ) {
			throw new RuntimeException( 'engel yazılmadı' );
		}

		$wrote = false;
		foreach ( $wpdb->writes as $write ) {
			if ( is_array( $write ) && 'insert' === $write[0] && ShortsSchema::blocks() === $write[1]
				&& 3 === (int) $write[2]['blocker_id'] && 7 === (int) $write[2]['blocked_id'] ) {
				$wrote = true;
			}
		}
		if ( ! $wrote ) {
			throw new RuntimeException( 'blok satırı iki hesabı taşımıyor' );
		}

		$wpdb->next_var = 1;

		try {
			if ( ! $repo->blocked_between( 3, 7 ) || ! $repo->blocked_between( 7, 3 ) ) {
				throw new RuntimeException( 'engel iki yönde okunmadı' );
			}

			$row = animeh_short_row();

			if ( $repo->visible_to( $row, 3 ) ) {
				throw new RuntimeException( 'engellenen hesap videoyu görmeye devam etti' );
			}
			if ( ! $repo->visible_to( $row, 7 ) ) {
				throw new RuntimeException( 'sahip kendi videosunu göremedi' );
			}

			$GLOBALS['__viewer'] = 3;

			$followed = ( new ShortsController() )->follow( new WP_REST_Request( array( 'id' => 7 ) ) );

			if ( ! $followed instanceof WP_Error || 'BLOCKED' !== $followed->get_error_code()
				|| 403 !== (int) ( $followed->get_error_data()['status'] ?? 0 ) ) {
				throw new RuntimeException( 'engelli hesap takip edebildi' );
			}

			$wpdb->rows   = array( 'shorts' => array( $row ) );
			$commented    = ( new ShortsController() )->add_comment(
				new WP_REST_Request( array( 'id' => 5, 'body' => 'merhaba' ) )
			);

			if ( ! $commented instanceof WP_Error || 'BLOCKED' !== $commented->get_error_code() ) {
				throw new RuntimeException( 'engelli hesap yorum yazabildi' );
			}

			$wpdb->next_var = null;
			$wpdb->rows     = array(
				'short_blocks' => array( array( 'blocked_id' => 7, 'created_at' => '2026-11-27 10:00:00' ) ),
			);

			$list = ( new ShortsSocialController() )->blocked()->get_data();

			if ( 1 !== count( $list['items'] ) || 7 !== (int) $list['items'][0]['user_id'] ) {
				throw new RuntimeException( 'engellenenler listesi boş ya da yanlış' );
			}
		} finally {
			$GLOBALS['__viewer'] = 0;
			$wpdb->next_var      = null;
		}

		if ( ! $repo->unblock( 3, 7 ) ) {
			throw new RuntimeException( 'engel kaldırılamadı' );
		}
	}
);

$wpdb->rows = array();
$wpdb->writes = array();

require __DIR__ . '/tok_library.php';

require __DIR__ . '/tok_phase2.php';
require __DIR__ . '/tok_feed.php';
require __DIR__ . '/tok_phase3.php';

/* ── Web sitesi (KuroBox): önbellek, CORS, bağlantılar, vekil IP ───── */

echo "\nWeb sitesi — önbellek, CORS, bağlantılar\n";

$web_reset = static function (): void {
	unset(
		$_SERVER['HTTP_AUTHORIZATION'],
		$_SERVER['HTTP_X_ANIMEH_CLIENT'],
		$_SERVER['HTTP_X_ANIMEH_PROXY_KEY'],
		$_SERVER['HTTP_CF_CONNECTING_IP'],
		$_SERVER['HTTP_ORIGIN']
	);
	unset(
		$GLOBALS['__options'][ \Animeh\Rest\WebSite::ORIGINS_OPTION ],
		$GLOBALS['__options'][ \Animeh\Rest\WebSite::URL_OPTION ],
		$GLOBALS['__options'][ \Animeh\Rest\WebSite::PROXY_KEY_OPTION ]
	);
	\Animeh\Rest\Auth::reset();
};

$web_get = static function ( string $route, array $headers = array() ): array {
	$response = new WP_REST_Response( array( 'items' => array( 1, 2 ) ), 200 );
	$response->set_matched_route( $route );
	$request          = new WP_REST_Request();
	$request->headers = $headers;

	return array( \Animeh\Rest\WebSite::cache_headers( $response, new WP_REST_Server(), $request ), $response );
};

step(
	'yeni katalog uçları kayıtlı',
	static function (): void {
		// Earlier sections clear the list; register the two owners again.
		$GLOBALS['__routes'] = array();
		( new \Animeh\Rest\CatalogController() )->register_routes();
		( new \Animeh\Rest\AuthController() )->register_routes();

		foreach ( array( '/catalog/works/(?P<id>[\w-]+)/episodes/(?P<number>\d+(?:\.\d{1,2})?)', '/catalog/sitemap', '/auth/password/reset' ) as $route ) {
			if ( ! in_array( $route, $GLOBALS['__routes'], true ) ) {
				throw new RuntimeException( 'kayıtlı değil: ' . $route );
			}
		}
		if ( 1 !== preg_match( '#^/catalog/works/(?P<id>[\w-]+)/episodes/(?P<number>\d+(?:\.\d{1,2})?)$#', '/catalog/works/one-piece/episodes/10.5' ) ) {
			throw new RuntimeException( 'ondalık numara rotaya uymuyor' );
		}
	}
);

step(
	'imzasız katalog yanıtı paylaşımlı önbelleğe uygun ve ETag taşıyor',
	static function () use ( $web_reset, $web_get ): void {
		$web_reset();
		[ $out ] = $web_get( '/animeh/v1/catalog/home' );

		if ( 'public, max-age=0, s-maxage=60' !== ( $out->headers['Cache-Control'] ?? '' ) ) {
			throw new RuntimeException( 'Cache-Control: ' . var_export( $out->headers['Cache-Control'] ?? null, true ) );
		}
		if ( ! str_starts_with( (string) ( $out->headers['ETag'] ?? '' ), 'W/"' ) ) {
			throw new RuntimeException( 'ETag yok' );
		}
		[ $genres ] = $web_get( '/animeh/v1/catalog/genres' );
		if ( 'public, max-age=0, s-maxage=3600' !== ( $genres->headers['Cache-Control'] ?? '' ) ) {
			throw new RuntimeException( 'genres ömrü yanlış' );
		}
	}
);

step(
	'aynı ETag ile gelen istek gövdesiz 304 alıyor',
	static function () use ( $web_reset, $web_get ): void {
		$web_reset();
		[ $first ] = $web_get( '/animeh/v1/catalog/works' );
		[ $second ] = $web_get( '/animeh/v1/catalog/works', array( 'if_none_match' => $first->headers['ETag'] ) );

		if ( 304 !== $second->get_status() || null !== $second->get_data() ) {
			throw new RuntimeException( '304 gelmedi: ' . $second->get_status() );
		}
		if ( ( $second->headers['ETag'] ?? '' ) !== $first->headers['ETag'] ) {
			throw new RuntimeException( '304 ETag taşımıyor' );
		}
		if ( true !== \Animeh\Rest\WebSite::serve_not_modified( false, $second ) ) {
			throw new RuntimeException( '304 gövdesi bastırılmıyor' );
		}
		if ( false !== \Animeh\Rest\WebSite::serve_not_modified( false, $first ) ) {
			throw new RuntimeException( '200 gövdesi bastırıldı' );
		}
	}
);

step(
	'token taşıyan istek private, no-store; kişisel uçlar hiç dokunulmuyor',
	static function () use ( $web_reset, $web_get ): void {
		$web_reset();
		$_SERVER['HTTP_AUTHORIZATION'] = 'Bearer ahp_' . str_repeat( 'a', 43 );
		[ $out ] = $web_get( '/animeh/v1/catalog/home' );
		$web_reset();

		if ( 'private, no-store' !== ( $out->headers['Cache-Control'] ?? '' ) || isset( $out->headers['ETag'] ) ) {
			throw new RuntimeException( 'tokenlı yanıt: ' . var_export( $out->headers, true ) );
		}

		[ $me ] = $web_get( '/animeh/v1/me' );
		if ( array() !== $me->headers ) {
			throw new RuntimeException( '/me başlık aldı' );
		}
	}
);

step(
	'CORS: varsayılan liste, sitenin kendisi, boş liste = eski davranış',
	static function () use ( $web_reset ): void {
		$web_reset();
		$allowed = static fn( string $o ): bool => \Animeh\Rest\WebSite::origin_allowed( $o );

		if ( ! $allowed( 'https://kurobox.xyz' ) || ! $allowed( 'https://site' ) || $allowed( 'https://evil.example' ) ) {
			throw new RuntimeException( 'varsayılan liste yanlış' );
		}

		\Animeh\Rest\WebSite::save_origins( "https://ornek.dev\nhttps://yol.dev/x" );
		if ( array( 'https://ornek.dev' ) !== \Animeh\Rest\WebSite::origins() || $allowed( 'https://kurobox.xyz' ) ) {
			throw new RuntimeException( 'kaydedilen liste uygulanmadı' );
		}

		\Animeh\Rest\WebSite::save_origins( '' );
		if ( ! $allowed( 'https://herhangi.example' ) ) {
			throw new RuntimeException( 'boş liste her kökeni yansıtmıyor' );
		}

		$web_reset();
		$GLOBALS['__cors_sent']  = false;
		$_SERVER['HTTP_ORIGIN'] = 'https://evil.example';
		\Animeh\Rest\WebSite::send_cors( false );
		$blocked = $GLOBALS['__cors_sent'];
		$_SERVER['HTTP_ORIGIN'] = 'https://www.kurobox.xyz';
		\Animeh\Rest\WebSite::send_cors( false );
		$web_reset();

		if ( $blocked || ! $GLOBALS['__cors_sent'] ) {
			throw new RuntimeException( 'send_cors izin kararını uygulamıyor' );
		}
	}
);

step(
	'web isteğinde oda ve şifre sıfırlama bağlantıları web sitesine gidiyor',
	static function () use ( $web_reset ): void {
		$web_reset();
		if ( 'https://site/oda/ABC123' !== \Animeh\Rest\SocialController::room_link( 'ABC123' ) ) {
			throw new RuntimeException( 'uygulama bağlantısı değişti' );
		}

		$_SERVER['HTTP_X_ANIMEH_CLIENT'] = 'web';
		$room = \Animeh\Rest\SocialController::room_link( 'ABC123' );

		$mail = "Sıfırlamak için:\n\nhttps://site/wp-login.php?action=rp&key=K3y&login=ali%20veli&wp_lang=tr_TR\n\nTeşekkürler";
		$kept = \Animeh\Rest\WebSite::reset_message( $mail, 'K3y', 'ali veli' );
		\Animeh\Rest\WebSite::mark_web_reset( true );
		$web = \Animeh\Rest\WebSite::reset_message( $mail, 'K3y', 'ali veli' );
		\Animeh\Rest\WebSite::mark_web_reset( false );
		$web_reset();

		if ( 'https://kurobox.xyz/oda/ABC123' !== $room ) {
			throw new RuntimeException( 'web oda bağlantısı: ' . $room );
		}
		if ( $kept !== $mail ) {
			throw new RuntimeException( 'işaretsiz sıfırlama e-postası değişti' );
		}
		if ( ! str_contains( $web, 'https://kurobox.xyz/sifre-sifirla?key=K3y&login=ali%20veli' ) || str_contains( $web, 'wp-login.php' ) ) {
			throw new RuntimeException( 'web e-postası: ' . $web );
		}
	}
);

step(
	'vekil IP yalnız Cloudflare ağı + doğru anahtarla değişiyor',
	static function () use ( $web_reset ): void {
		$web_reset();
		$saved_remote = $_SERVER['REMOTE_ADDR'] ?? null;

		$_SERVER['REMOTE_ADDR']           = '172.68.10.10';
		$_SERVER['HTTP_CF_CONNECTING_IP'] = '203.0.113.7';
		$_SERVER['HTTP_X_ANIMEH_PROXY_KEY'] = 'gizli-anahtar';
		$no_key = \Animeh\Rest\WebSite::client_ip();

		\Animeh\Rest\WebSite::save_proxy_key( 'gizli-anahtar' );
		$good = \Animeh\Rest\WebSite::client_ip();

		$_SERVER['HTTP_X_ANIMEH_PROXY_KEY'] = 'yanlis';
		$wrong = \Animeh\Rest\WebSite::client_ip();

		$_SERVER['HTTP_X_ANIMEH_PROXY_KEY'] = 'gizli-anahtar';
		$_SERVER['REMOTE_ADDR']             = '198.51.100.2';
		$outside = \Animeh\Rest\WebSite::client_ip();

		$stored = (string) get_option( \Animeh\Rest\WebSite::PROXY_KEY_OPTION, '' );

		if ( null === $saved_remote ) {
			unset( $_SERVER['REMOTE_ADDR'] );
		} else {
			$_SERVER['REMOTE_ADDR'] = $saved_remote;
		}
		$web_reset();

		same_values( array( '172.68.10.10', '203.0.113.7', '172.68.10.10', '198.51.100.2' ), array( $no_key, $good, $wrong, $outside ) );
		if ( str_contains( $stored, 'gizli-anahtar' ) ) {
			throw new RuntimeException( 'anahtar düz metin saklandı' );
		}
	}
);

echo "\n" . $passed . '/' . ( $passed + $failures ) . " kontrol geçti\n";

exit( $failures > 0 ? 1 : 0 );
