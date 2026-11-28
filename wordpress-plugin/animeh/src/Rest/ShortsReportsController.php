<?php
/**
 * AnimehTok report submission and moderation queue endpoints (Task B6).
 *
 * Allows signed-in users to report shorts or comments once per target, and
 * moderators (`Permissions::require_moderate`) to review and resolve reports.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\B2Client;
use Animeh\Storage\ShortsLibraryRepository;
use Animeh\Storage\ShortsRepository;
use Animeh\Storage\StorageSettings;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;
use WP_User;

/**
 * REST controller for short/comment reports and moderation queue resolution.
 */
final class ShortsReportsController {

	/** @var ShortsLibraryRepository */
	private ShortsLibraryRepository $library;

	/** @var ShortsRepository */
	private ShortsRepository $shorts;

	/** @var callable(): bool */
	private $moderator_check;

	/**
	 * Constructor.
	 *
	 * @param ShortsLibraryRepository|null $library         Library/reports repository.
	 * @param (callable(): bool)|null      $moderator_check Optional moderator predicate (for tests).
	 * @param ShortsRepository|null        $shorts          Core shorts repository.
	 */
	public function __construct(
		?ShortsLibraryRepository $library = null,
		?callable $moderator_check = null,
		?ShortsRepository $shorts = null
	) {
		$this->shorts          = $shorts ?? new ShortsRepository();
		$this->library         = $library ?? new ShortsLibraryRepository( $this->shorts );
		$this->moderator_check = $moderator_check ?? array( Permissions::class, 'current_user_can_moderate' );
	}

	/**
	 * Register B6 REST routes.
	 */
	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;
		$guard     = array( AuthController::class, 'require_login' );
		$moderate  = array( Permissions::class, 'require_moderate' );

		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/report',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'report_short' ),
				'permission_callback' => $guard,
				'args'                => array(
					'id'     => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'reason' => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'note'   => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_textarea_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/comments/(?P<id>\d+)/report',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'report_comment' ),
				'permission_callback' => $guard,
				'args'                => array(
					'id'     => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'reason' => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'note'   => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_textarea_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/admin/shorts/reports',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'admin_index' ),
				'permission_callback' => $moderate,
				'args'                => array(
					'status'   => array( 'type' => 'string', 'default' => 'open', 'sanitize_callback' => 'sanitize_text_field' ),
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 30, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/admin/shorts/reports/(?P<id>\d+)/resolve',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'resolve' ),
				'permission_callback' => $moderate,
				'args'                => array(
					'id'     => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'action' => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
				),
			)
		);
	}

	/* ── User reporting ──────────────────────────────────────────────── */

	/**
	 * POST /shorts/{id}/report
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function report_short( WP_REST_Request $request ) {
		$reason = ShortsLibraryRepository::valid_reason( (string) ( $request->get_param( 'reason' ) ?? '' ) );
		if ( null === $reason ) {
			return $this->bad_reason();
		}

		$viewer   = get_current_user_id();
		$short_id = (int) $request->get_param( 'id' );
		$short    = $this->shorts->find( $short_id, $viewer );

		if ( null === $short ) {
			return new WP_Error( 'NOT_FOUND', __( 'Video bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
		}

		$note   = $this->clamp_note( (string) ( $request->get_param( 'note' ) ?? '' ) );
		$result = $this->library->create_report( $viewer, 'short', $short_id, $reason, $note );

		return $this->report_response( $result['row'], $result['created'] );
	}

	/**
	 * POST /shorts/comments/{id}/report
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function report_comment( WP_REST_Request $request ) {
		$reason = ShortsLibraryRepository::valid_reason( (string) ( $request->get_param( 'reason' ) ?? '' ) );
		if ( null === $reason ) {
			return $this->bad_reason();
		}

		$viewer     = get_current_user_id();
		$comment_id = (int) $request->get_param( 'id' );
		$comment    = $this->shorts->comment( $comment_id );

		if ( null === $comment ) {
			return new WP_Error( 'NOT_FOUND', __( 'Yorum bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
		}

		// Do not allow probing comments on private videos the reporter cannot see.
		if ( null === $this->shorts->find( (int) $comment['short_id'], $viewer ) ) {
			return new WP_Error( 'NOT_FOUND', __( 'Yorum bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
		}

		$note   = $this->clamp_note( (string) ( $request->get_param( 'note' ) ?? '' ) );
		$result = $this->library->create_report( $viewer, 'comment', $comment_id, $reason, $note );

		return $this->report_response( $result['row'], $result['created'] );
	}

	/* ── Moderation queue ────────────────────────────────────────────── */

	/**
	 * GET /admin/shorts/reports
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function admin_index( WP_REST_Request $request ) {
		if ( ! $this->is_moderator() ) {
			return $this->forbidden_mod();
		}

		$status   = ShortsLibraryRepository::normalise_report_status( (string) ( $request->get_param( 'status' ) ?? 'open' ) );
		$offset   = (int) ( $request->get_param( 'offset' ) ?? 0 );
		$per_page = (int) ( $request->get_param( 'per_page' ) ?? 30 );
		$page     = $this->library->list_reports( $status, $per_page, $offset );

		$short_ids   = array();
		$comment_ids = array();
		foreach ( $page['rows'] as $row ) {
			$kind = (string) $row['target_kind'];
			$tid  = (int) $row['target_id'];
			if ( 'short' === $kind ) {
				$short_ids[] = $tid;
			} elseif ( 'comment' === $kind ) {
				$comment_ids[] = $tid;
			}
		}

		$shorts_map   = $this->library->find_shorts_by_ids( $short_ids );
		$comments_map = $this->library->find_comments_by_ids( $comment_ids );

		$settings = StorageSettings::load();
		$client   = array() !== $shorts_map && $settings->is_configured() && ! $settings->public_bucket
			? new B2Client( $settings )
			: null;

		$reporters = array();
		$names     = array();
		$items     = array();

		foreach ( $page['rows'] as $row ) {
			$reporter_id = (int) $row['reporter_id'];
			if ( ! isset( $reporters[ $reporter_id ] ) ) {
				$reporters[ $reporter_id ] = $this->reporter_payload( $reporter_id );
			}

			$target_kind = (string) $row['target_kind'];
			$target_id   = (int) $row['target_id'];
			$target      = $this->target_preview(
				$target_kind,
				$target_id,
				$shorts_map,
				$comments_map,
				$settings,
				$client,
				$names
			);

			$items[] = array(
				'id'          => (int) $row['id'],
				'reporter_id' => $reporter_id,
				'reporter'    => $reporters[ $reporter_id ],
				'target_kind' => $target_kind,
				'target_id'   => $target_id,
				'target'      => $target,
				'reason'      => (string) $row['reason'],
				'note'        => (string) $row['note'],
				'status'      => (string) $row['status'],
				'created_at'  => (string) $row['created_at'],
			);
		}

		return new WP_REST_Response(
			array(
				'items'    => $items,
				'total'    => $page['total'],
				'has_more' => $page['has_more'],
			)
		);
	}

	/**
	 * POST /admin/shorts/reports/{id}/resolve
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function resolve( WP_REST_Request $request ) {
		if ( ! $this->is_moderator() ) {
			return $this->forbidden_mod();
		}

		$action = ShortsLibraryRepository::normalise_resolve_action( (string) ( $request->get_param( 'action' ) ?? '' ) );
		if ( null === $action ) {
			return new WP_Error(
				'BAD_ACTION',
				__( 'Geçersiz işlem. dismiss veya remove olmalı.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		$report_id = (int) $request->get_param( 'id' );
		$report    = $this->library->find_report( $report_id );

		if ( null === $report ) {
			return new WP_Error( 'NOT_FOUND', __( 'Şikâyet bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
		}

		$target_kind = (string) $report['target_kind'];
		$target_id   = (int) $report['target_id'];

		if ( 'dismiss' === $action ) {
			$closed = $this->library->dismiss_report( $report_id );

			return new WP_REST_Response(
				array(
					'ok'           => true,
					'action'       => 'dismiss',
					'status'       => 'dismissed',
					'target_kind'  => $target_kind,
					'target_id'    => $target_id,
					'closed_count' => $closed,
				)
			);
		}

		// Action = remove: delete the target through ShortsRepository's public
		// deletion chain and close every remaining open report on that target.
		if ( 'short' === $target_kind ) {
			$this->shorts->delete( $target_id );
		} elseif ( 'comment' === $target_kind ) {
			$this->shorts->delete_comment( $target_id );
		}

		$closed = $this->library->close_open_reports_for_target( $target_kind, $target_id, 'removed' );

		return new WP_REST_Response(
			array(
				'ok'           => true,
				'action'       => 'remove',
				'status'       => 'removed',
				'target_kind'  => $target_kind,
				'target_id'    => $target_id,
				'closed_count' => $closed,
			)
		);
	}

	/* ── Helpers ─────────────────────────────────────────────────────── */

	/**
	 * Format the response for report creation/deduplication.
	 *
	 * @param array<string, mixed> $row     Report row.
	 * @param bool                 $created Whether a new row was inserted.
	 */
	private function report_response( array $row, bool $created ): WP_REST_Response {
		return new WP_REST_Response(
			array(
				'id'          => (int) $row['id'],
				'target_kind' => (string) $row['target_kind'],
				'target_id'   => (int) $row['target_id'],
				'reason'      => (string) $row['reason'],
				'note'        => (string) $row['note'],
				'status'      => (string) $row['status'],
				'created'     => $created,
				'created_at'  => (string) $row['created_at'],
			),
			$created ? 201 : 200
		);
	}

	/**
	 * Minimal reporter profile payload.
	 *
	 * @param int $user_id Account id.
	 * @return array<string, mixed>
	 */
	private function reporter_payload( int $user_id ): array {
		$user = get_userdata( $user_id );

		if ( ! $user instanceof WP_User ) {
			return array(
				'id'           => 0,
				'username'     => '',
				'display_name' => __( 'Silinmiş hesap', 'animeh' ),
				'avatar'       => '',
			);
		}

		return array(
			'id'           => $user_id,
			'username'     => (string) $user->user_login,
			'display_name' => (string) $user->display_name,
			'avatar'       => AuthController::avatar_url( $user_id ),
		);
	}

	/**
	 * Build a compact preview payload for a reported video or comment, or null if deleted.
	 *
	 * @param string                              $target_kind  'short' or 'comment'.
	 * @param int                                 $target_id    Target id.
	 * @param array<int, array<string, mixed>>    $shorts_map   Batch-fetched short rows.
	 * @param array<int, array<string, mixed>>    $comments_map Batch-fetched comment rows.
	 * @param StorageSettings                     $settings     Storage settings for cover URLs.
	 * @param B2Client|null                       $client       Presigning client when private bucket.
	 * @param array<int, string>                  $names        Per-request user display-name cache.
	 * @return array<string, mixed>|null
	 */
	private function target_preview(
		string $target_kind,
		int $target_id,
		array $shorts_map,
		array $comments_map,
		StorageSettings $settings,
		?B2Client $client,
		array &$names
	): ?array {
		if ( 'short' === $target_kind ) {
			$short = $shorts_map[ $target_id ] ?? null;
			if ( null === $short ) {
				return null;
			}

			return array(
				'id'           => (int) $short['id'],
				'slug'         => (string) $short['slug'],
				'cover_url'    => $this->cover_url( (string) $short['thumb_key'], $settings, $client ),
				'description'  => ShortsLibraryRepository::excerpt( (string) $short['description'], 120 ),
				'creator_name' => $this->account_name( (int) $short['user_id'], $names ),
			);
		}

		if ( 'comment' === $target_kind ) {
			$comment = $comments_map[ $target_id ] ?? null;
			if ( null === $comment ) {
				return null;
			}

			return array(
				'id'          => (int) $comment['id'],
				'short_id'    => (int) $comment['short_id'],
				'body'        => ShortsLibraryRepository::excerpt( (string) $comment['body'], 160 ),
				'author_name' => $this->account_name( (int) $comment['user_id'], $names ),
			);
		}

		return null;
	}

	/**
	 * Resolve a readable account name with per-request caching.
	 *
	 * @param int                $user_id Account id.
	 * @param array<int, string> $names   Cache map.
	 */
	private function account_name( int $user_id, array &$names ): string {
		if ( isset( $names[ $user_id ] ) ) {
			return $names[ $user_id ];
		}

		$user = get_userdata( $user_id );
		if ( ! $user instanceof WP_User ) {
			$names[ $user_id ] = __( 'Silinmiş hesap', 'animeh' );
			return $names[ $user_id ];
		}

		$display           = trim( (string) $user->display_name );
		$names[ $user_id ] = '' !== $display ? $display : (string) $user->user_login;

		return $names[ $user_id ];
	}

	/**
	 * Resolve a cover image URL from a storage key without triggering network calls.
	 *
	 * @param string          $key      Thumb storage key.
	 * @param StorageSettings $settings Storage settings.
	 * @param B2Client|null   $client   Optional B2 presigner.
	 */
	private function cover_url( string $key, StorageSettings $settings, ?B2Client $client ): string {
		if ( '' === $key || ! $settings->is_configured() ) {
			return '';
		}

		if ( $settings->public_bucket ) {
			$friendly = $settings->friendly_url( $key );
			return '' !== $friendly ? $friendly : $settings->s3_url( $key );
		}

		return null === $client ? '' : $client->presign_get( $key );
	}

	/**
	 * Check moderator permission through the injected predicate.
	 */
	private function is_moderator(): bool {
		$check = $this->moderator_check;
		return (bool) $check();
	}

	/**
	 * Trim and clamp a report note to the maximum character length.
	 *
	 * @param string $raw Raw note.
	 */
	private function clamp_note( string $raw ): string {
		return mb_substr( trim( $raw ), 0, ShortsLibraryRepository::MAX_NOTE_LENGTH, 'UTF-8' );
	}

	/**
	 * 400 BAD_REASON helper.
	 */
	private function bad_reason(): WP_Error {
		return new WP_Error(
			'BAD_REASON',
			__( 'Geçersiz şikâyet nedeni.', 'animeh' ),
			array( 'status' => 400 )
		);
	}

	/**
	 * 403 moderator-only helper.
	 */
	private function forbidden_mod(): WP_Error {
		return new WP_Error(
			'FORBIDDEN',
			__( 'Bu işlem için moderatör yetkisi gerekir.', 'animeh' ),
			array( 'status' => 403 )
		);
	}
}
