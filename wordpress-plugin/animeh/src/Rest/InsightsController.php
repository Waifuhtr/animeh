<?php
/**
 * The weekly release calendar, what friends are watching, and the recap.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\CatalogSchema;
use Animeh\Storage\FrameRepository;
use Animeh\Storage\SocialRepository;
use Animeh\Support\ChapterNumber;
use Animeh\Support\GenreTally;
use Animeh\Support\ReleaseSchedule;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;
use WP_User;

/**
 * Read-only summaries built from the catalogue and the history table.
 */
final class InsightsController {

	/** User meta: "0" hides what this person watches from their friends. */
	public const SHARE_META = 'animeh_share_activity';

	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;
		$signed_in = static fn(): bool => is_user_logged_in();

		register_rest_route(
			$namespace,
			'/catalog/schedule',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'schedule' ),
				'permission_callback' => '__return_true',
			)
		);

		register_rest_route(
			$namespace,
			'/social/activity',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'activity' ),
				'permission_callback' => $signed_in,
			)
		);

		register_rest_route(
			$namespace,
			'/me/privacy',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'privacy' ),
					'permission_callback' => $signed_in,
				),
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'set_privacy' ),
					'permission_callback' => $signed_in,
					'args'                => array(
						'share_activity' => array( 'type' => 'boolean', 'required' => true ),
					),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/recap',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'recap' ),
				'permission_callback' => $signed_in,
				'args'                => array(
					'period' => array( 'type' => 'string', 'default' => 'month', 'enum' => array( 'month', 'year' ) ),
				),
			)
		);
	}

	/**
	 * The week ahead: every series still coming out, under the day it
	 * usually does.
	 */
	public function schedule(): WP_REST_Response {
		global $wpdb;

		$episodes = CatalogSchema::episodes();
		$works    = CatalogSchema::works();
		$since    = gmdate( 'Y-m-d H:i:s', time() - 120 * DAY_IN_SECONDS );

		$rows = $wpdb->get_results( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
				"SELECT e.work_id, e.number, e.published_at, w.title, w.title_english, w.kind, w.poster_url, w.slug
				 FROM {$episodes} e
				 INNER JOIN {$works} w ON w.id = e.work_id
				 WHERE w.published = 1 AND w.status = 'airing'
				   AND e.published = 1 AND e.published_at >= %s
				 ORDER BY e.published_at DESC
				 LIMIT 3000",
				$since
			),
			ARRAY_A
		);

		$by_work = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$id = (int) $row['work_id'];
			if ( ! isset( $by_work[ $id ] ) ) {
				$by_work[ $id ] = array( 'row' => $row, 'dates' => array() );
			}
			if ( count( $by_work[ $id ]['dates'] ) < ReleaseSchedule::SAMPLE ) {
				$by_work[ $id ]['dates'][] = (string) $row['published_at'];
			}
		}

		$today = gmdate( 'Y-m-d' );
		$days  = array();
		for ( $day = 1; $day <= 7; $day++ ) {
			$days[ $day ] = array();
		}

		foreach ( $by_work as $id => $entry ) {
			$guess = ReleaseSchedule::guess( $entry['dates'], $today );
			if ( null === $guess ) {
				continue;
			}

			$row = $entry['row'];

			$days[ $guess['weekday'] ][] = array(
				'work_id'     => $id,
				'slug'        => (string) $row['slug'],
				'title'       => (string) ( '' !== (string) $row['title'] ? $row['title'] : $row['title_english'] ),
				'kind'        => (string) $row['kind'],
				'poster_url'  => (string) $row['poster_url'],
				'last_number' => ChapterNumber::label( $row['number'] ?? 0 ),
				'last_date'   => $guess['last'],
				'next_date'   => $guess['next'],
			);
		}

		$out = array();
		foreach ( $days as $weekday => $items ) {
			usort( $items, static fn( array $a, array $b ): int => strcmp( $a['title'], $b['title'] ) );
			$out[] = array(
				'weekday' => $weekday,
				'items'   => $items,
			);
		}

		return new WP_REST_Response( array( 'days' => $out ) );
	}

	/**
	 * What friends have watched and read in the last two weeks.
	 *
	 * Only friends who have not turned sharing off, and only published works.
	 */
	public function activity(): WP_REST_Response {
		global $wpdb;

		$me      = get_current_user_id();
		$friends = array();

		foreach ( ( new SocialRepository() )->friends( $me ) as $edge ) {
			$id = (int) $edge['friend_id'];
			if ( $id > 0 && self::shares( $id ) ) {
				$friends[] = $id;
			}
		}

		if ( array() === $friends ) {
			return new WP_REST_Response( array( 'items' => array() ) );
		}

		$history  = CatalogSchema::history();
		$episodes = CatalogSchema::episodes();
		$works    = CatalogSchema::works();
		$in       = implode( ',', array_map( 'intval', $friends ) );
		$since    = gmdate( 'Y-m-d H:i:s', time() - 14 * DAY_IN_SECONDS );

		$rows = $wpdb->get_results( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
				"SELECT h.user_id, h.work_id, h.episode_id, h.completed, h.updated_at,
				        e.number, w.title, w.title_english, w.kind, w.poster_url
				 FROM {$history} h
				 INNER JOIN {$episodes} e ON e.id = h.episode_id
				 INNER JOIN {$works} w ON w.id = h.work_id
				 WHERE h.user_id IN ({$in}) AND h.updated_at >= %s AND w.published = 1
				 ORDER BY h.updated_at DESC
				 LIMIT 200",
				$since
			),
			ARRAY_A
		);

		// One line per person per series: a binge of six episodes is one
		// thing a friend did, not six.
		$seen  = array();
		$items = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$key = $row['user_id'] . ':' . $row['work_id'];
			if ( isset( $seen[ $key ] ) ) {
				continue;
			}
			$seen[ $key ] = true;

			$person = self::person( (int) $row['user_id'] );
			if ( null === $person ) {
				continue;
			}

			$items[] = array(
				'user'         => $person,
				'work_id'      => (int) $row['work_id'],
				'work_title'   => (string) ( '' !== (string) $row['title'] ? $row['title'] : $row['title_english'] ),
				'work_kind'    => (string) $row['kind'],
				'poster_url'   => (string) $row['poster_url'],
				'episode_id'   => (int) $row['episode_id'],
				'number_label' => ChapterNumber::label( $row['number'] ?? 0 ),
				'completed'    => (bool) $row['completed'],
				'at'           => (string) $row['updated_at'],
			);

			if ( count( $items ) >= 50 ) {
				break;
			}
		}

		return new WP_REST_Response( array( 'items' => $items ) );
	}

	public function privacy(): WP_REST_Response {
		return new WP_REST_Response( array( 'share_activity' => self::shares( get_current_user_id() ) ) );
	}

	/**
	 * @param WP_REST_Request $request Request.
	 */
	public function set_privacy( WP_REST_Request $request ): WP_REST_Response {
		$share = (bool) $request->get_param( 'share_activity' );
		update_user_meta( get_current_user_id(), self::SHARE_META, $share ? '1' : '0' );

		return new WP_REST_Response( array( 'share_activity' => $share ) );
	}

	/**
	 * This month or this year, in numbers.
	 *
	 * Built from the history table, which keeps one row per episode with the
	 * last time it was touched — so a row counts in the period it was last
	 * watched in, which is close enough for a summary.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function recap( WP_REST_Request $request ): WP_REST_Response {
		global $wpdb;

		$period = 'year' === $request->get_param( 'period' ) ? 'year' : 'month';
		$user   = get_current_user_id();
		$start  = ReleaseSchedule::period_start( $period, time() );

		$history  = CatalogSchema::history();
		$works    = CatalogSchema::works();

		$rows = $wpdb->get_results( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
				"SELECT h.work_id, h.completed, h.watched_seconds, h.updated_at,
				        w.kind, w.title, w.title_english, w.poster_url, w.genres
				 FROM {$history} h
				 INNER JOIN {$works} w ON w.id = h.work_id
				 WHERE h.user_id = %d AND h.updated_at >= %s",
				$user,
				$start
			),
			ARRAY_A
		);

		$seconds  = 0;
		$episodes = 0;
		$chapters = 0;
		$novel    = 0;
		$days     = array();
		$per_work = array();

		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$kind = (string) $row['kind'];
			$done = (bool) $row['completed'];

			if ( CatalogSchema::KIND_MANGA === $kind ) {
				$chapters += $done ? 1 : 0;
			} elseif ( CatalogSchema::KIND_NOVEL === $kind ) {
				$novel += $done ? 1 : 0;
			} else {
				$episodes += $done ? 1 : 0;
				$seconds  += (int) $row['watched_seconds'];
			}

			$days[ substr( (string) $row['updated_at'], 0, 10 ) ] = true;

			$id = (int) $row['work_id'];
			if ( ! isset( $per_work[ $id ] ) ) {
				$decoded         = json_decode( (string) $row['genres'], true );
				$per_work[ $id ] = array(
					'work_id'    => $id,
					'title'      => (string) ( '' !== (string) $row['title'] ? $row['title'] : $row['title_english'] ),
					'kind'       => $kind,
					'poster_url' => (string) $row['poster_url'],
					'count'      => 0,
					'genres'     => is_array( $decoded ) ? array_map( 'strval', $decoded ) : array(),
				);
			}
			++$per_work[ $id ]['count'];
		}

		$top = array_values( $per_work );
		usort( $top, static fn( array $a, array $b ): int => $b['count'] <=> $a['count'] ?: strcmp( $a['title'], $b['title'] ) );

		$genres = GenreTally::top( array_map( static fn( array $w ): array => $w['genres'], $per_work ), 5 );

		return new WP_REST_Response(
			array(
				'period'           => $period,
				'start'            => substr( $start, 0, 10 ),
				'seconds_watched'  => $seconds,
				'episodes'         => $episodes,
				'manga_chapters'   => $chapters,
				'novel_chapters'   => $novel,
				'works'            => count( $per_work ),
				'active_days'      => count( $days ),
				'top_works'        => array_map(
					static fn( array $w ): array => array(
						'work_id'    => $w['work_id'],
						'title'      => $w['title'],
						'kind'       => $w['kind'],
						'poster_url' => $w['poster_url'],
						'count'      => $w['count'],
					),
					array_slice( $top, 0, 3 )
				),
				'top_genres'       => $genres,
			)
		);
	}

	/** Whether somebody lets friends see what they watch; on unless turned off. */
	public static function shares( int $user_id ): bool {
		return '0' !== (string) get_user_meta( $user_id, self::SHARE_META, true );
	}

	/**
	 * A friend as the feed draws them: no e-mail, nothing private.
	 *
	 * @param int $user_id User.
	 * @return array<string, mixed>|null
	 */
	private static function person( int $user_id ): ?array {
		static $cache = array();

		if ( array_key_exists( $user_id, $cache ) ) {
			return $cache[ $user_id ];
		}

		$user = get_userdata( $user_id );
		if ( ! $user instanceof WP_User ) {
			$cache[ $user_id ] = null;
			return null;
		}

		$cache[ $user_id ] = array(
			'id'           => $user_id,
			'username'     => $user->user_login,
			'display_name' => $user->display_name,
			'avatar'       => AuthController::avatar_url( $user_id ),
			'frame'        => FrameRepository::payload_for_user( $user_id ),
		);

		return $cache[ $user_id ];
	}
}
