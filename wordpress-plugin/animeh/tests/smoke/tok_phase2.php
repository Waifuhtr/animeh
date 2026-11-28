<?php
/**
 * Faz 2 smoke: bahsetmeler, sabitleme, beğenmeme, öneri.
 *
 * Same fake `$wpdb` as run.php: writes are recorded, reads come from the
 * fixtures set here. The point is the shape of what reaches the database —
 * a wrong `WHERE`, a mention that skips a block, a pin that is not unique.
 *
 * @package Animeh
 */

use Animeh\Rest\ShortsController;
use Animeh\Storage\ShortsRepository;

$repo = new ShortsRepository();

step(
	'bahsetme: e-posta değil, kendisi değil, Türkçe katlanmış',
	static function () use ( $wpdb, $repo ): void {
		$kaan        = new WP_User();
		$kaan->ID    = 21;
		$kaan->user_login = 'kaan_7';

		$irem        = new WP_User();
		$irem->ID    = 22;
		$irem->user_login = 'irem';

		$self        = new WP_User();
		$self->ID    = 7;
		$self->user_login = 'kullanici7';

		$GLOBALS['__users'] = array( $kaan, $irem, $self );
		$wpdb->writes       = array();
		$wpdb->next_var     = null;

		$targets = $repo->sync_mentions(
			5,
			31,
			7,
			'selam @Kaan_7 ve @İrem. ve kaan@example.com ve @kullanici7'
		);

		if ( array( 21, 22 ) !== $targets ) {
			throw new RuntimeException( 'bahsedilenler yanlış: ' . wp_json_encode( $targets ) );
		}

		$stored = array();
		foreach ( $wpdb->writes as $write ) {
			if ( 'insert' === $write[0] && 'wp_animeh_short_mentions' === $write[1] ) {
				$stored[] = (int) $write[2]['user_id'];
			}
		}
		sort( $stored );

		if ( array( 21, 22 ) !== $stored ) {
			throw new RuntimeException( 'mentions satırı yanlış: ' . wp_json_encode( $stored ) );
		}

		$GLOBALS['__users'] = array();
	}
);

step(
	'bahsetme: engel varsa satır da bildirim de yok',
	static function () use ( $wpdb, $repo ): void {
		$kaan             = new WP_User();
		$kaan->ID         = 21;
		$kaan->user_login = 'kaan_7';

		$GLOBALS['__users'] = array( $kaan );
		$wpdb->writes       = array();
		// blocked_between() asks get_var(); any row means a block.
		$wpdb->next_var = '9';

		$targets = $repo->sync_mentions( 5, 32, 7, 'hey @kaan_7' );

		if ( array() !== $targets ) {
			throw new RuntimeException( 'engelli kullanıcıya bahsetme gitti' );
		}

		foreach ( $wpdb->writes as $write ) {
			if ( 'insert' === $write[0] && 'wp_animeh_short_mentions' === $write[1] ) {
				throw new RuntimeException( 'engelli kullanıcı için satır yazıldı' );
			}
		}

		$wpdb->next_var     = null;
		$GLOBALS['__users'] = array();
	}
);

step(
	'sabitleme: yalnız video sahibi, video başına tek',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array(
			'short_comments' => array(
				array(
					'id'            => 31,
					'short_id'      => 5,
					'user_id'       => 8,
					'body'          => 'süper',
					'like_count'    => 3,
					'dislike_count' => 0,
					'pinned'        => 1,
					'creator_liked' => 1,
					'parent_id'     => 0,
					'reply_count'   => 0,
					'created_at'    => '2026-11-01 10:00:00',
				),
			),
		);

		// Not the owner: the response is a 403, and nothing is written.
		$GLOBALS['__viewer'] = 8;
		$wpdb->next_var      = '7';
		$wpdb->writes        = array();

		$denied = ( new ShortsController() )->pin_comment( new WP_REST_Request( array( 'id' => 31 ) ) );
		if ( ! is_wp_error( $denied ) || 403 !== ( $denied->get_error_data()['status'] ?? 0 ) ) {
			throw new RuntimeException( 'sahibi olmayan sabitleyebildi' );
		}

		$GLOBALS['__viewer'] = 7;
		$wpdb->next_var      = '7';

		$response = ( new ShortsController() )->pin_comment( new WP_REST_Request( array( 'id' => 31 ) ) );
		$data     = $response->get_data();

		if ( ! is_array( $data ) || empty( $data['pinned'] ) ) {
			throw new RuntimeException( 'sabitlenen yorum pinned dönmedi' );
		}

		// One per video: the previous pin is cleared before the new one is set.
		$cleared = false;
		foreach ( $wpdb->queries as $sql ) {
			if ( preg_match( '/UPDATE\s+wp_animeh_short_comments\s+SET\s+pinned\s*=\s*0\s+WHERE\s+short_id/i', (string) $sql ) ) {
				$cleared = true;
			}
		}

		if ( ! $cleared ) {
			throw new RuntimeException( 'önceki sabitleme temizlenmedi' );
		}

		$unpinned = ( new ShortsController() )->unpin_comment( new WP_REST_Request( array( 'id' => 31 ) ) );
		if ( ! is_array( $unpinned->get_data() ) ) {
			throw new RuntimeException( 'sabitleme kaldırılamadı' );
		}

		$wpdb->rows = array();
		$wpdb->next_var = null;
		$GLOBALS['__viewer'] = 0;
	}
);

step(
	'beğenmeme: sayı gösterilmez, top sıralamasında eksi',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array(
			'short_comments' => array(
				array(
					'id'            => 31,
					'short_id'      => 5,
					'user_id'       => 8,
					'body'          => 'süper',
					'like_count'    => 3,
					'dislike_count' => 1,
					'pinned'        => 0,
					'creator_liked' => 0,
					'parent_id'     => 0,
					'reply_count'   => 0,
					'created_at'    => '2026-11-01 10:00:00',
				),
			),
		);

		$GLOBALS['__viewer'] = 9;
		$wpdb->writes        = array();

		$response = ( new ShortsController() )->dislike_comment( new WP_REST_Request( array( 'id' => 31 ) ) );
		$data     = $response->get_data();

		if ( ! is_array( $data ) || ! array_key_exists( 'disliked', $data ) ) {
			throw new RuntimeException( 'beğenmeme yanıtı eksik' );
		}

		if ( array_key_exists( 'dislike_count', $data ) ) {
			throw new RuntimeException( 'beğenmeme sayısı sızdı' );
		}

		$inserted = false;
		foreach ( $wpdb->writes as $write ) {
			if ( 'insert' === $write[0] && 'wp_animeh_short_comment_dislikes' === $write[1] ) {
				$inserted = true;
			}
		}

		if ( ! $inserted ) {
			throw new RuntimeException( 'beğenmeme kaydedilmedi' );
		}

		// The top sort subtracts the count on signed integers; unsigned
		// subtraction wraps and would float a disliked comment to the top.
		$repo = new ShortsRepository();
		$wpdb->queries = array();
		$repo->comments( 5, 0, 20, 0, 'top' );

		$top_sql = end( $wpdb->queries );
		if ( ! is_string( $top_sql ) || ! str_contains( $top_sql, 'CAST( like_count AS SIGNED )' ) ) {
			throw new RuntimeException( 'top sıralaması işaretli çıkarma kullanmıyor' );
		}

		$GLOBALS['__viewer'] = 0;
		$wpdb->rows          = array();
	}
);

step(
	'yorum beğenisi: video sahibi beğenirse creator_liked',
	static function () use ( $wpdb ): void {
		$wpdb->rows = array(
			'short_comments' => array(
				array(
					'id'            => 31,
					'short_id'      => 5,
					'user_id'       => 8,
					'body'          => 'süper',
					'like_count'    => 4,
					'dislike_count' => 0,
					'pinned'        => 0,
					'creator_liked' => 0,
					'parent_id'     => 0,
					'reply_count'   => 0,
					'created_at'    => '2026-11-01 10:00:00',
				),
			),
		);

		$GLOBALS['__viewer'] = 7;
		$wpdb->next_var      = '7';
		$wpdb->writes        = array();

		( new ShortsController() )->like_comment( new WP_REST_Request( array( 'id' => 31 ) ) );

		$flagged = false;
		foreach ( $wpdb->writes as $write ) {
			if ( 'update' === $write[0] && isset( $write[2]['creator_liked'] ) && 1 === (int) $write[2]['creator_liked'] ) {
				$flagged = true;
			}
		}

		if ( ! $flagged ) {
			throw new RuntimeException( 'video sahibinin beğenisi creator_liked yazmadı' );
		}

		$GLOBALS['__viewer'] = 0;
		$wpdb->next_var      = null;
		$wpdb->rows          = array();
	}
);

step(
	'öneri: arkadaşlarının takip ettiklerinden, takip edilmeyenler',
	static function () use ( $wpdb ): void {
		$repo          = new ShortsRepository();
		$wpdb->queries = array();

		$repo->suggest_creators( 7, 'anime' );

		$sql = implode( "\n", array_map( 'strval', $wpdb->queries ) );

		foreach ( array( 'f1', 'f2', 'NOT IN', 'GROUP BY' ) as $needle ) {
			if ( ! str_contains( $sql, $needle ) ) {
				throw new RuntimeException( 'öneri sorgusu eksik: ' . $needle );
			}
		}
	}
);
