<?php
/**
 * Faz 3 smoke: zamanlanmış paylaşım (B9), çan filtreleri (D1), ses yeniden
 * kullanımı (E3), dikiş (E4), arkadaşlar akışı (C3) ve Faz C bağlantıları.
 *
 * Everything here runs against SQLite through the plugin's real repository
 * methods and real tables, so "the query says so" is not the standard: a row
 * is written, the method is called, and the row is read back.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

use Animeh\Rest\ShortsController;
use Animeh\Storage\ShortsFeedSchema;
use Animeh\Storage\ShortsLibraryRepository;
use Animeh\Storage\ShortsRepository;
use Animeh\Storage\ShortsSchema;

$__tok_phase3_standalone = ! isset( $passed );

if ( ! function_exists( 'step' ) ) {
	$GLOBALS['failures'] = 0;
	$GLOBALS['passed']   = 0;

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
		} catch ( Throwable $error ) {
			++$failures;
			echo "  FAIL {$name}\n       " . get_class( $error ) . ': ' . $error->getMessage() . "\n";
		}
	}
}

if ( ! function_exists( 'same' ) ) {
	/**
	 * Assert two values match.
	 *
	 * @param mixed  $want Expected.
	 * @param mixed  $got  Actual.
	 * @param string $what Description on failure.
	 */
	function same( $want, $got, string $what ): void {
		if ( $want !== $got ) {
			throw new RuntimeException(
				$what . ': ' . var_export( $want, true ) . ' bekleniyordu, ' . var_export( $got, true ) . ' geldi'
			);
		}
	}
}

require_once __DIR__ . '/../sql/wpdb-sqlite.php';

$__prev_wpdb       = $GLOBALS['wpdb'] ?? null;
$__prev_viewer     = $GLOBALS['__viewer'] ?? 0;
$__prev_transients = $GLOBALS['__transients'] ?? array();
$__prev_delta      = $GLOBALS['__delta'] ?? array();

/**
 * SQLite wpdb translating the MySQL-only clauses these repositories use.
 */
$__p3_sql = new class() extends SqliteWpdb {

	private function translate_mysql( string $sql ): string {
		$sql = (string) preg_replace( '/\bINSERT\s+IGNORE\s+INTO\b/i', 'INSERT OR IGNORE INTO', $sql );
		$sql = (string) preg_replace( '/\bGREATEST\s*\(/i', 'MAX(', $sql );
		$sql = (string) preg_replace(
			"/TIMESTAMPDIFF\s*\(\s*HOUR\s*,\s*([^,]+?)\s*,\s*('[^']*')\s*\)/i",
			'((julianday($2) - julianday($1)) * 24.0)',
			$sql
		);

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

try {
	$GLOBALS['__delta']      = array();
	$GLOBALS['__transients'] = array();
	$GLOBALS['wpdb']         = new FakeWpdb();

	ShortsSchema::install();
	$__base_statements = $GLOBALS['__delta'];

	$GLOBALS['__delta'] = array();
	ShortsFeedSchema::install();
	$__feed_statements = $GLOBALS['__delta'];

	$GLOBALS['wpdb'] = $__p3_sql;

	foreach ( array_merge( $__base_statements, $__feed_statements ) as $statement ) {
		$__p3_sql->create( $statement );
	}

	$repo = new ShortsRepository();
	$now  = static fn(): string => current_time( 'mysql', true );

	/**
	 * Insert one published video and return its id.
	 *
	 * @param int   $user  Creator.
	 * @param array $extra Extra row values.
	 */
	$video = static function ( int $user, array $extra = array() ) use ( $repo ): int {
		static $n = 0;
		++$n;

		return (int) $repo->create(
			array_merge(
				array(
					'user_id'     => $user,
					'slug'        => 'v-' . $user . '-' . $n,
					'description' => 'test',
					'storage_key' => 'animehtok/u' . $user . '/v.mp4',
					'published'   => true,
				),
				$extra
			)
		);
	};

	// --- B9 -------------------------------------------------------------

	step(
		'B9: zamanlanmış video sahibine görünür, başkasına görünmez',
		static function () use ( $repo, $video ): void {
			$id = $video( 901, array( 'publish_at' => gmdate( 'Y-m-d H:i:s', time() + 3600 ) ) );

			same( $id, (int) ( $repo->find( $id, 901 )['id'] ?? 0 ), 'sahibi görüyor' );
			same( null, $repo->find( $id, 902 ), 'başkası görmüyor' );

			$feed = array_map( 'intval', array_column( $repo->for_you( 0, 40, 0 ), 'id' ) );
			same( false, in_array( $id, $feed, true ), 'imzasız akışta yok' );

			$repo->delete( $id );
		}
	);

	step(
		'B9: zamanı gelen videoyu açar, takipçiye bir kez haber verir',
		static function () use ( $repo, $video, $now, $__p3_sql ): void {
			$author  = 911;
			$follower = 912;
			$id      = $video( $author, array( 'publish_at' => gmdate( 'Y-m-d H:i:s', time() - 60 ) ) );

			$__p3_sql->insert( ShortsSchema::follows(), array( 'follower_id' => $follower, 'target_id' => $author, 'created_at' => $now() ) );

			$opened = ShortsRepository::publish_due();
			same( true, $opened >= 1, 'en az bir video açıldı' );

			$row = $repo->find( $id, $author );
			same( null, $row['publish_at'], 'zamanlama temizlendi' );
			same( 1, (int) $row['published'], 'yayında' );

			$queued = (int) $__p3_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsSchema::notify_queue() . " WHERE to_user = {$follower} AND type = 'scheduled_live'" // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared
			);
			same( 1, $queued, 'takipçiye bir bildirim kuyruğa girdi' );

			ShortsRepository::publish_due();

			$again = (int) $__p3_sql->get_var(
				'SELECT COUNT(*) FROM ' . ShortsSchema::notify_queue() . " WHERE to_user = {$follower} AND type = 'scheduled_live'" // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared
			);
			same( 1, $again, 'ikinci tur aynı bildirimi tekrarlamadı' );

			$repo->delete( $id );
		}
	);

	// --- D1 -------------------------------------------------------------

	step(
		'D1: çan kind=mentions yalnızca bahsetmeleri döndürüyor',
		static function () use ( $repo, $video, $now, $__p3_sql ): void {
			$owner = 921;
			$actor = 922;
			$id    = $video( $owner );

			$__p3_sql->insert( ShortsSchema::likes(), array( 'short_id' => $id, 'user_id' => $actor, 'created_at' => $now() ) );

			$comment_id = (int) $__p3_sql->insert(
				ShortsSchema::comments(),
				array( 'short_id' => $id, 'user_id' => $actor, 'body' => '@sahip selam', 'created_at' => $now() )
			);

			// A mention is only a mention when somebody else did it: the actor
			// must come from the comment, not from the video owner.
			$__p3_sql->insert( ShortsSchema::mentions(), array( 'short_id' => $id, 'comment_id' => $comment_id, 'user_id' => $owner, 'created_at' => $now() ) );
			same( true, $comment_id > 0, 'yorum yazıldı' );

			$mentions = $repo->notifications( $owner, 40, 'mentions' );
			same( array( 'mention' ), array_values( array_unique( array_column( $mentions, 'kind' ) ) ), 'yalnız mention' );

			$likes = $repo->notifications( $owner, 40, 'likes' );
			same( array( 'like' ), array_values( array_unique( array_column( $likes, 'kind' ) ) ), 'yalnız like' );

			$all = array_column( $repo->notifications( $owner, 40, 'all' ), 'kind' );
			same( true, in_array( 'mention', $all, true ) && in_array( 'like', $all, true ) && in_array( 'comment', $all, true ), 'all üçünü de taşıyor' );

			$repo->delete( $id );
		}
	);

	// --- E3 -------------------------------------------------------------

	step(
		'E3: ses yeniden kullanılınca yeni ses açılmıyor, kullanım sayısı artıyor',
		static function () use ( $repo, $video, $__p3_sql ): void {
			$sound_id = $repo->create_sound( 'dans müziği', 'Kullanıcı 930', 930 );
			same( true, $sound_id > 0, 'ses açıldı' );

			$first  = $video( 930, array( 'sound_id' => $sound_id ) );
			$second = $video( 931, array( 'sound_id' => $sound_id ) );

			// complete_upload does this for every video that names a sound.
			$repo->attach_sound( $sound_id, $first );
			$repo->attach_sound( $sound_id, $second );

			$sounds = (int) $__p3_sql->get_var( 'SELECT COUNT(*) FROM ' . ShortsSchema::sounds() ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared
			same( 1, $sounds, 'ikinci video yeni ses açmadı' );

			$sound = $repo->sound( $sound_id );
			same( 2, (int) $sound['use_count'], 'yeniden kullanım sayacı artırdı' );
			same( $first, (int) $sound['origin_short_id'], 'kaynak ilk videoda kaldı' );

			$repo->delete( $first );
			$repo->delete( $second );
			$__p3_sql->query( 'DELETE FROM ' . ShortsSchema::sounds() . ' WHERE id = ' . (int) $sound_id ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared
		}
	);

	// --- E4 -------------------------------------------------------------

	step(
		'E4: dikiş bağı yazılıyor ve satırda geri okunuyor',
		static function () use ( $repo, $video ): void {
			$source = $video( 940 );
			$stitch = $video( 941, array( 'stitch_of' => $source ) );

			same( $source, (int) $repo->find( $stitch, 941 )['stitch_of'], 'dikiş kaynağı' );
			same( 1, (int) $repo->find( $source, 941 )['allow_stitch'], 'varsayılan izin açık' );

			$repo->delete( $source );
			same( 0, (int) $repo->find( $stitch, 941 )['stitch_of'], 'kaynak silinince bağ koptu' );

			$repo->delete( $stitch );
		}
	);

	// --- C3 -------------------------------------------------------------

	step(
		'C3: arkadaşlar akışı yalnızca karşılıklı takibi getiriyor',
		static function () use ( $repo, $video, $now, $__p3_sql ): void {
			$me      = 951;
			$friend  = 952;
			$one_way = 953;

			$mutual = $video( $friend );
			$single = $video( $one_way );

			foreach ( array( array( $me, $friend ), array( $friend, $me ), array( $me, $one_way ) ) as $pair ) {
				$__p3_sql->insert( ShortsSchema::follows(), array( 'follower_id' => $pair[0], 'target_id' => $pair[1], 'created_at' => $now() ) );
			}

			$ids = array_map( 'intval', array_column( $repo->friends_feed( $me, 40, 0 ), 'id' ) );

			same( true, in_array( $mutual, $ids, true ), 'karşılıklı takip akışta' );
			same( false, in_array( $single, $ids, true ), 'tek yönlü takip akışta değil' );

			$repo->delete( $mutual );
			$repo->delete( $single );
		}
	);

	// --- (a) ------------------------------------------------------------

	step(
		'(a) girişli akış sıralayıcıyı kullanıyor, imzasız akış onu çağırmıyor',
		static function () use ( $repo, $video ): void {
			$viewer = 961;
			$id     = $video( 962 );
			$id2    = $video( 963 );

			$GLOBALS['__transients'] = array();

			$ranked = $repo->for_you( $viewer, 40, 0 );
			same( true, count( $ranked ) >= 2, 'sıralayıcı satır döndürdü' );

			$keys = array_keys( $GLOBALS['__transients'] );
			same( true, array() !== $keys, 'girişli akış sıralayıcı önbelleğini yazdı' );

			$GLOBALS['__transients'] = array();
			$repo->for_you( 0, 40, 0 );
			same( array(), $GLOBALS['__transients'], 'imzasız akış sıralayıcıyı çağırmadı' );

			$repo->delete( $id );
			$repo->delete( $id2 );
		}
	);

	// --- (b) ------------------------------------------------------------

	step(
		'(b) profil bayrakları okunuyor, yazılıyor ve gönderilmeyince korunuyor',
		static function (): void {
			$GLOBALS['__viewer'] = 971;
			$controller          = new ShortsController();

			$default = $controller->my_profile()->get_data();
			same( true, $default['liked_public'], 'varsayılan beğeni herkese açık' );
			same( true, $default['profile_views'], 'varsayılan profil görüntüleme açık' );

			$saved = $controller->save_profile(
				new WP_REST_Request( array( 'liked_public' => false, 'profile_views' => false ) )
			)->get_data();

			same( false, $saved['liked_public'], 'beğeni kapatıldı' );
			same( false, $saved['profile_views'], 'profil görüntüleme kapatıldı' );

			$kept = $controller->save_profile( new WP_REST_Request( array( 'bio' => 'yeni' ) ) )->get_data();
			same( false, $kept['liked_public'], 'gönderilmeyen bayrak korundu' );
			same( false, $kept['profile_views'], 'gönderilmeyen bayrak korundu' );

			$GLOBALS['__viewer'] = 0;
		}
	);

	// --- (c) ------------------------------------------------------------

	step(
		'(c) profil oynatma listeleri ucu sahibin listelerini döndürüyor',
		static function () use ( $now, $__p3_sql ): void {
			$owner = 981;

			$__p3_sql->insert( ShortsSchema::playlists(), array( 'user_id' => $owner, 'name' => 'favoriler', 'created_at' => $now() ) );
			$__p3_sql->insert( ShortsSchema::playlists(), array( 'user_id' => $owner, 'name' => 'izlenecekler', 'created_at' => $now() ) );

			$names = array_column( ( new ShortsLibraryRepository() )->playlists_by_user( $owner ), 'name' );
			sort( $names );
			same( array( 'favoriler', 'izlenecekler' ), $names, 'oynatma listeleri' );

			$GLOBALS['__viewer'] = 0;
			$response            = ( new ShortsController() )->user_playlists( new WP_REST_Request( array( 'id' => $owner ) ) );
			same( 2, count( $response->get_data()['items'] ), 'uç iki liste döndürdü' );

			$missing = ( new ShortsController() )->user_playlists( new WP_REST_Request( array( 'id' => 0 ) ) );
			same( 'animeh_short_not_found', $missing->get_error_code(), 'olmayan hesap 404' );
		}
	);
} finally {
	$GLOBALS['wpdb']         = $__prev_wpdb;
	$GLOBALS['__viewer']     = $__prev_viewer;
	$GLOBALS['__transients'] = $__prev_transients;
	$GLOBALS['__delta']      = $__prev_delta;
}

if ( $__tok_phase3_standalone ) {
	echo "\n" . $passed . '/' . ( $passed + $failures ) . " kontrol geçti\n";
	exit( $failures > 0 ? 1 : 0 );
}
