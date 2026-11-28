<?php
/**
 * Notifications written down now, sent a moment later.
 *
 * A like, a comment or a follow used to push to Firebase from inside the
 * request that caused it. That made a request wait on a service that can be
 * slow, and made a notification lost whenever FCM was slow enough for PHP to
 * be killed. Here the request writes one row — a local insert — and the
 * sending happens after the response: once at shutdown where the SAPI allows
 * it, otherwise on the once-a-minute cron.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

/**
 * The outbound notification queue.
 */
final class NotificationQueue {

	/**
	 * Cron event that drains the queue.
	 */
	public const HOOK = 'animeh_notify_drain';

	/**
	 * How many rows one drain takes.
	 */
	private const BATCH = 20;

	/**
	 * Give up after this many tries.
	 */
	private const MAX_ATTEMPTS = 3;

	/**
	 * A claim older than this is a caller that died mid-send; take it back.
	 */
	private const STALE_MINUTES = 10;

	/**
	 * Wall clock, replaceable so the budget can be tested without waiting.
	 *
	 * @var callable(): float
	 */
	private $clock;

	/**
	 * @param callable|null $clock Returns seconds as a float; defaults to microtime.
	 */
	public function __construct( ?callable $clock = null ) {
		$this->clock = $clock ?? static fn(): float => microtime( true );
	}

	/**
	 * Hook the drain up: the minute schedule, the cron event, and the
	 * after-response pass.
	 */
	public static function register(): void {
		add_filter( 'cron_schedules', array( self::class, 'schedules' ) );
		add_action( self::HOOK, array( self::class, 'cron_drain' ) );
		add_action( 'shutdown', array( self::class, 'after_response' ), 100 );

		if ( function_exists( 'wp_next_scheduled' ) && false === wp_next_scheduled( self::HOOK ) ) {
			wp_schedule_event( time() + MINUTE_IN_SECONDS, 'animeh_minute', self::HOOK );
		}
	}

	/**
	 * A once-a-minute schedule, because WordPress has none.
	 *
	 * @param array<string, array<string, mixed>> $schedules Schedules.
	 * @return array<string, array<string, mixed>> Schedules.
	 */
	public static function schedules( $schedules ) {
		if ( ! isset( $schedules['animeh_minute'] ) ) {
			$schedules['animeh_minute'] = array(
				'interval' => MINUTE_IN_SECONDS,
				'display'  => __( 'Dakikada bir', 'animeh' ),
			);
		}

		return $schedules;
	}

	/**
	 * Cron callback.
	 */
	public static function cron_drain(): void {
		( new self() )->drain();
	}

	/**
	 * One batch after the response has left, where the SAPI can do that.
	 *
	 * On PHP-FPM `fastcgi_finish_request()` sends everything and closes the
	 * connection, so nobody waits for this. Everywhere else the cron drain is
	 * the only path, which is why it exists even when this does.
	 */
	public static function after_response(): void {
		if ( ! function_exists( 'fastcgi_finish_request' ) ) {
			return;
		}

		if ( ! self::waiting() ) {
			return;
		}

		fastcgi_finish_request();

		( new self() )->drain( self::BATCH );
	}

	/**
	 * Is there anything waiting?
	 */
	private static function waiting(): bool {
		global $wpdb;

		$table = ShortsSchema::notify_queue();

		return null !== $wpdb->get_var( "SELECT id FROM {$table} WHERE claimed_at IS NULL LIMIT 1" ); // phpcs:ignore WordPress.DB.PreparedSQL.InterpolatedNotPrepared
	}

	/**
	 * Queue a notification for each of these users.
	 *
	 * @param int[]                 $user_ids Who to tell.
	 * @param string                $type     What happened: like, comment, follow…
	 * @param string                $title    Notification title.
	 * @param string                $body     Notification body.
	 * @param array<string, string> $data     What the app reads on the tap.
	 * @return int Rows written.
	 */
	public function push( array $user_ids, string $type, string $title, string $body, array $data = array() ): int {
		global $wpdb;

		$recipients = array_values( array_unique( array_filter( array_map( 'intval', $user_ids ) ) ) );

		if ( array() === $recipients ) {
			return 0;
		}

		$table  = ShortsSchema::notify_queue();
		$weighs = (string) wp_json_encode( $data );
		$now    = current_time( 'mysql', true );
		$rows   = 0;

		foreach ( $recipients as $user_id ) {
			$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				$table,
				array(
					'to_user'    => $user_id,
					'type'       => $type,
					'title'      => $title,
					'body'       => $body,
					'data'       => '' === $weighs ? '{}' : $weighs,
					'attempts'   => 0,
					'created_at' => $now,
					'claimed_at' => null,
					'token'      => '',
			),
				array( '%d', '%s', '%s', '%s', '%s', '%d', '%s', '%s', '%s' )
			);

			if ( false !== $inserted ) {
				++$rows;
			}
		}

		return $rows;
	}

	/**
	 * Take up to $limit waiting rows, each one for this caller only.
	 *
	 * The claim is a compare-and-set: rows are picked with `claimed_at IS
	 * NULL`, then stamped with a token that only this call knows, and read
	 * back by that token. Two drains overlapping therefore never deliver the
	 * same row twice — the second one either claims other rows or none.
	 *
	 * @param int $limit How many rows at most.
	 * @return array<int, object> Claimed rows.
	 */
	public function claim_once( int $limit = self::BATCH ): array {
		global $wpdb;

		$table = ShortsSchema::notify_queue();

		// A row whose claimer died mid-send sits claimed forever otherwise.
		$wpdb->query( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			$wpdb->prepare(
				"UPDATE {$table} SET claimed_at = NULL, token = '' WHERE claimed_at IS NOT NULL AND claimed_at < %s",
				gmdate( 'Y-m-d H:i:s', time() - self::STALE_MINUTES * MINUTE_IN_SECONDS )
			)
		);

		$ids   = $wpdb->get_col( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			$wpdb->prepare( "SELECT id FROM {$table} WHERE claimed_at IS NULL ORDER BY id ASC LIMIT %d", max( 1, $limit ) )
		);

		if ( array() === $ids ) {
			return array();
		}

		$list  = implode( ',', array_map( 'intval', $ids ) );
		$token = bin2hex( random_bytes( 8 ) );

		$stamped = $wpdb->query( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			$wpdb->prepare(
				"UPDATE {$table} SET claimed_at = %s, token = %s, attempts = attempts + 1 WHERE claimed_at IS NULL AND id IN ({$list})",
				current_time( 'mysql', true ),
				$token
			)
		);

		if ( ! $stamped ) {
			return array();
		}

		return $wpdb->get_results( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			$wpdb->prepare( "SELECT * FROM {$table} WHERE token = %s ORDER BY id ASC", $token )
		);
	}

	/**
	 * Claim and deliver one batch.
	 *
	 * A row leaves the queue when it was delivered or when it has failed
	 * MAX_ATTEMPTS times; between those it goes back for the next pass.
	 *
	 * @param int $limit          How many rows at most.
	 * @param int $budget_seconds Wall-clock time this pass may take; the rows
	 *                            it did not reach go back to the queue.
	 * @return int How many were delivered.
	 */
	public function drain( int $limit = self::BATCH, int $budget_seconds = 20 ): int {
		global $wpdb;

		$rows = $this->claim_once( $limit );

		if ( array() === $rows ) {
			return 0;
		}

		$table     = ShortsSchema::notify_queue();
		$notifier  = new Notifier();
		$delivered = 0;
		$deadline  = $this->now() + max( 1, $budget_seconds );
		$touched   = 0;

		foreach ( $rows as $row ) {
			// Out of time: give every row this pass did not reach back to the
			// queue, so the next cron pass picks it up instead of waiting for
			// the ten-minute reclaim.
			if ( $this->now() >= $deadline ) {
				$rest = array_slice( $rows, $touched );
				$this->release( $rest );
				break;
			}

			++$touched;

			$data = json_decode( (string) $row->data, true );
			$data = is_array( $data ) ? $data : array();

			$sent = $notifier->deliver( (int) $row->to_user, (string) $row->title, (string) $row->body, $data );

			if ( $sent > 0 || (int) $row->attempts >= self::MAX_ATTEMPTS ) {
				$wpdb->delete( $table, array( 'id' => (int) $row->id ), array( '%d' ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				if ( $sent > 0 ) {
					++$delivered;
				}
				continue;
			}

			$wpdb->query( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
				$wpdb->prepare( "UPDATE {$table} SET claimed_at = NULL, token = '' WHERE id = %d", (int) $row->id )
			);
		}

		return $delivered;
	}

	/**
	 * Current time in seconds, through the injectable clock.
	 */
	private function now(): float {
		return (float) ( $this->clock )();
	}

	/**
	 * Put claimed rows back without counting a try against them.
	 *
	 * @param array<int, object> $rows Rows claimed by this pass.
	 */
	private function release( array $rows ): void {
		global $wpdb;

		if ( array() === $rows ) {
			return;
		}

		$table = ShortsSchema::notify_queue();
		$ids   = implode( ',', array_map( static fn( $row ): int => (int) $row->id, $rows ) );

		$wpdb->query( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			"UPDATE {$table} SET claimed_at = NULL, token = '', attempts = attempts - 1 WHERE id IN ({$ids})"
		);
	}
}
