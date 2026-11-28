<?php
/**
 * AnimehTok's endpoints.
 *
 * A short video shelf on the same account as everything else, and on the same
 * bucket, under `animehtok/<kullanıcı>/`. Deliberately *not* on the same
 * counters: nothing here writes history, awards a point or reaches a
 * leaderboard, because time spent scrolling is not time spent watching an
 * episode and the app should not pretend otherwise.
 *
 * Uploading goes straight from the phone to storage. The plugin only signs the
 * parts and records the row afterwards — a forty megabyte video through PHP is
 * a memory limit waiting to be hit on somebody else's host.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\B2Client;
use Animeh\Storage\LogRepository;
use Animeh\Storage\Notifier;
use Animeh\Storage\ShortsLibraryRepository;
use Animeh\Storage\ShortsRepository;
use Animeh\Storage\StorageSettings;
use Animeh\Support\Hashtag;
use Animeh\Support\ImageBrightness;
use Animeh\Support\Schedule;
use Animeh\Support\StorageKey;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;
use WP_User;

/**
 * The short-video endpoints.
 */
final class ShortsController {

	/**
	 * Longest video accepted, in seconds.
	 *
	 * Three minutes. Past that it is not a short, and the feed's whole promise
	 * — that the next one is one swipe away — stops being true.
	 */
	private const MAX_DURATION_SECONDS = 180;

	/**
	 * Largest video accepted, in bytes.
	 */
	private const MAX_VIDEO_BYTES = 300 * 1024 * 1024;

	/**
	 * Videos one account may publish in a rolling day.
	 *
	 * Generous for a person, and a ceiling for a script: without it one
	 * account could fill the bucket at the bucket owner's expense.
	 */
	private const MAX_UPLOADS_PER_DAY = 20;

	/**
	 * Upload sessions one account may open in a day, finished or not.
	 *
	 * Higher than the publish limit because a dropped connection opens a
	 * second session for the same video.
	 */
	private const MAX_UPLOAD_STARTS_PER_DAY = 40;

	/**
	 * The container types accepted, by file extension.
	 *
	 * The type stored with the object is decided here, never taken from the
	 * request: a client-chosen type is how an "mp4" is served to a browser
	 * as text/html.
	 */
	private const VIDEO_TYPES = array(
		'mp4'  => 'video/mp4',
		'm4v'  => 'video/mp4',
		'mov'  => 'video/quicktime',
		'webm' => 'video/webm',
	);

	/**
	 * Largest cover image accepted, in bytes.
	 */
	private const MAX_COVER_BYTES = 2 * 1024 * 1024;

	/**
	 * Longest caption, in characters.
	 */
	private const MAX_DESCRIPTION = 2200;

	/** Longest AnimehTok biography, in characters. */
	private const MAX_BIO = 300;

	/** Longest link, in characters. */
	private const MAX_LINK = 300;

	/** User meta holding the AnimehTok biography. */
	private const BIO_META = 'animeh_tok_bio';

	/** User meta holding the link under it. */
	private const LINK_META = 'animeh_tok_link';

	/** User meta holding when the bell was last opened. */
	private const SEEN_META = 'animeh_tok_seen_at';

	/**
	 * Longest comment, in characters.
	 */
	private const MAX_COMMENT = 1000;

	/**
	 * Register the routes.
	 */
	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;
		$guard     = array( AuthController::class, 'require_login' );
		$manage    = array( Permissions::class, 'require_manage' );

		// The feed is readable signed out, like the catalogue: a wall in front
		// of the first video is a wall in front of the reason to sign up.
		register_rest_route(
			$namespace,
			'/shorts/feed',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'feed' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'tab'      => array(
						'type'    => 'string',
						'default' => 'foryou',
						'enum'    => array( 'foryou', 'following', 'friends' ),
					),
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 10, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/uploads',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'begin_upload' ),
				'permission_callback' => $guard,
				'args'                => array(
					'filename'     => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'size'         => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'content_type' => array( 'type' => 'string', 'default' => 'video/mp4', 'sanitize_callback' => 'sanitize_text_field' ),
					'description'  => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_textarea_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/uploads/complete',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'complete_upload' ),
				'permission_callback' => $guard,
				'args'                => array(
					'key'         => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'upload_id'   => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'slug'        => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'parts'       => array( 'required' => true, 'type' => 'array' ),
					'description' => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_textarea_field' ),
					'duration_ms' => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'width'       => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'height'      => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'size'        => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'sound_title' => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
					'sound_id'    => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'stitch_of'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'publish_at'  => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
					'adult'       => array( 'type' => 'boolean', 'default' => false ),
					'fit_mode'    => array(
						'type'    => 'string',
						'default' => ShortsRepository::FIT_ORIGINAL,
						'enum'    => array( ShortsRepository::FIT_ORIGINAL, ShortsRepository::FIT_FILL ),
					),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/cover',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'upload_cover' ),
				'permission_callback' => $guard,
				'args'                => array(
					'id' => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/download',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'download' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'id' => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'show' ),
					'permission_callback' => '__return_true',
					'args'                => array(
						'id' => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					),
				),
				array(
					'methods'             => WP_REST_Server::EDITABLE,
					'callback'            => array( $this, 'update' ),
					'permission_callback' => $guard,
					'args'                => array(
						'id'          => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
						'description' => array( 'type' => 'string', 'sanitize_callback' => 'sanitize_textarea_field' ),
					),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'destroy' ),
					'permission_callback' => $guard,
					'args'                => array(
						'id' => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/like',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'like' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'unlike' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/save',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'save' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'unsave' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
			)
		);

		// Signed out too: a view is a view, and the number under a video is
		// wrong if half the people watching are not counted.
		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/view',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'view' ),
				'permission_callback' => '__return_true',
				'args'                => $this->id_arg(),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/comments',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'comments' ),
					'permission_callback' => '__return_true',
					'args'                => array(
						'id'       => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
						'parent'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
						'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
						'per_page' => array( 'type' => 'integer', 'default' => 20, 'sanitize_callback' => 'absint' ),
						'sort'     => array(
							'type'    => 'string',
							'default' => 'top',
							'enum'    => array( 'top', 'new' ),
						),
					),
				),
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'add_comment' ),
					'permission_callback' => $guard,
					'args'                => array(
						'id'     => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
						'body'   => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_textarea_field' ),
						'parent' => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/comments/(?P<id>\d+)',
			array(
				'methods'             => WP_REST_Server::DELETABLE,
				'callback'            => array( $this, 'delete_comment' ),
				'permission_callback' => $guard,
				'args'                => $this->id_arg(),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/comments/(?P<id>\d+)/like',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'like_comment' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'unlike_comment' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/tags/(?P<tag>[^/]+)',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'tag_page' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					// Not sanitize_text_field: it deletes percent-encoded octets,
					// which is every Turkish letter in a path. See Hashtag::from_path.
					'tag'      => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => array( Hashtag::class, 'from_path' ) ),
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 21, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/tags',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'trending_tags' ),
				'permission_callback' => '__return_true',
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/sounds/(?P<id>\d+)',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'sound_page' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'id'       => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 21, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		// Renaming a sound: its creator, or a moderator.
		register_rest_route(
			$namespace,
			'/shorts/sounds/(?P<id>\d+)/rename',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'rename_sound' ),
				'permission_callback' => $guard,
				'args'                => array(
					'id'    => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'title' => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/users/(?P<id>\d+)',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'creator' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'id'       => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 21, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		// The playlists a profile shows. Playlists carry no privacy column, so
		// every one of them is public — asking somebody else's account only
		// reveals lists they could already see on the profile.
		register_rest_route(
			$namespace,
			'/shorts/users/(?P<id>\d+)/playlists',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'user_playlists' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'id' => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/users/(?P<id>\d+)/follow',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'follow' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'unfollow' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
			)
		);

		// Creators to suggest when the friends feed has nothing in it.
		register_rest_route(
			$namespace,
			'/shorts/users/suggest',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'suggest' ),
				'permission_callback' => $guard,
				'args'                => array(
					'q' => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
				),
			)
		);

		// The creator's one pinned comment on a video.
		register_rest_route(
			$namespace,
			'/shorts/comments/(?P<id>\d+)/pin',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'pin_comment' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'unpin_comment' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
			)
		);

		// A private downvote: it moves a comment down the top sort and is
		// never rendered as a count.
		register_rest_route(
			$namespace,
			'/shorts/comments/(?P<id>\d+)/dislike',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'dislike_comment' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'undislike_comment' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/search',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'search' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'q'      => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					// `top` is the mixed page the app shows first; the other
					// values are the tabs above it, one section each.
					'type'   => array(
						'type'    => 'string',
						'default' => 'top',
						'enum'    => array( 'top', 'videos', 'tags', 'sounds', 'creators' ),
					),
					'offset' => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/explore',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'explore' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 20, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'mine' ),
				'permission_callback' => $guard,
				'args'                => array(
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 21, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/saved',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'saved' ),
				'permission_callback' => $guard,
				'args'                => array(
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 21, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/stats',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'stats' ),
				'permission_callback' => $guard,
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/notifications',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'notifications' ),
				'permission_callback' => $guard,
				'args'                => array(
					'kind' => array(
						'type'    => 'string',
						'default' => 'all',
						'enum'    => array( 'all', 'likes', 'comments', 'mentions', 'followers' ),
					),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/notifications/seen',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'mark_seen' ),
				'permission_callback' => $guard,
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/profile',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'my_profile' ),
					'permission_callback' => $guard,
				),
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'save_profile' ),
					'permission_callback' => $guard,
					'args'                => array(
						'bio'           => array( 'type' => 'string', 'default' => '' ),
						'link'          => array( 'type' => 'string', 'default' => '' ),
						// No default: the app decides whether it is touching them.
						'liked_public'  => array( 'type' => 'boolean' ),
						'profile_views' => array( 'type' => 'boolean' ),
					),
				),
			)
		);

		// Moderation: a moderator can take any video down, and the row and the
		// stored objects go together.
		register_rest_route(
			$namespace,
			'/admin/shorts',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'admin_index' ),
				'permission_callback' => $manage,
				'args'                => array(
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 30, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/admin/shorts/(?P<id>\d+)',
			array(
				'methods'             => WP_REST_Server::DELETABLE,
				'callback'            => array( $this, 'admin_delete' ),
				'permission_callback' => $manage,
				'args'                => $this->id_arg(),
			)
		);
	}

	/* ── Feed and one video ──────────────────────────────────────────── */

	/**
	 * A page of the feed.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function feed( WP_REST_Request $request ): WP_REST_Response {
		$repo     = new ShortsRepository();
		$user_id  = get_current_user_id();
		$per_page = (int) $request->get_param( 'per_page' );
		$offset   = (int) $request->get_param( 'offset' );

		$tab = (string) $request->get_param( 'tab' );

		if ( 'following' === $tab ) {
			$rows = $repo->following_feed( $user_id, $per_page, $offset );
		} elseif ( 'friends' === $tab ) {
			$rows = $repo->friends_feed( $user_id, $per_page, $offset );
		} else {
			$rows = $repo->for_you( $user_id, $per_page, $offset );
		}

		$response = array(
			'items' => $this->payloads( $rows, $repo, $user_id ),
			'tab'   => $tab,
		);

		// An empty friends tab is the moment to offer somebody to follow, not a
		// dead screen: the app shows these under "Keşfet".
		if ( 'friends' === $tab && array() === $rows && $user_id > 0 ) {
			$response['suggestions'] = array_map(
				array( $this, 'creator_payload' ),
				$repo->suggest_creators( $user_id, '', 5 )
			);
		}

		return new WP_REST_Response( $response );
	}

	/**
	 * The explore page: ranked discovery, no follow graph involved.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function explore( WP_REST_Request $request ): WP_REST_Response {
		$repo   = new ShortsRepository();
		$viewer = get_current_user_id();
		$rows   = $repo->explore( (int) $request->get_param( 'per_page' ), (int) $request->get_param( 'offset' ), $viewer );

		return new WP_REST_Response( array( 'items' => $this->payloads( $rows, $repo, $viewer ) ) );
	}

	/**
	 * One video.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function show( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$short = $repo->find( (int) $request->get_param( 'id' ), get_current_user_id() );

		if ( null === $short || ( empty( $short['published'] ) && ! $this->may_edit( $short ) ) ) {
			return $this->not_found();
		}

		return new WP_REST_Response( $this->present( $short ) );
	}

	/**
	 * One video row as the app wants it.
	 *
	 * Public so the share slug and the social routes can answer with the same
	 * shape `/shorts/{id}` does instead of a second, drifting copy.
	 *
	 * @param array<string, mixed> $short Video row.
	 * @return array<string, mixed>
	 */
	public function present( array $short ): array {
		$items = $this->payloads( array( $short ), new ShortsRepository(), get_current_user_id() );

		return $items[0];
	}

	/**
	 * A download link for a video the creator allowed to be saved.
	 *
	 * The link is the same signed storage address the player uses, with a
	 * longer life, because a download starts after the tap and may be saved
	 * by the phone long after.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function download( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$short = $repo->find( (int) $request->get_param( 'id' ), get_current_user_id() );

		if ( null === $short || empty( $short['published'] ) ) {
			return $this->not_found();
		}

		if ( empty( $short['allow_download'] ) ) {
			return new WP_Error(
				'animeh_download_off',
				__( 'Bu videoyu indirmeye izin verilmiyor.', 'animeh' ),
				array( 'status' => 403 )
			);
		}

		$settings = StorageSettings::load();
		$client   = $settings->is_configured() ? new B2Client( $settings ) : null;
		$key      = (string) $short['storage_key'];

		$url = $this->url_for( $key, $settings, $client );

		if ( '' === $url ) {
			return new WP_Error(
				'animeh_storage_unconfigured',
				__( 'Depolama yapılandırılmamış.', 'animeh' ),
				array( 'status' => 503 )
			);
		}

		return new WP_REST_Response(
			array(
				'url'        => $url,
				'filename'   => 'animeh-' . (int) $short['id'] . '.mp4',
				'mime'       => (string) ( $short['mime'] ?? 'video/mp4' ),
				'expires_in' => DAY_IN_SECONDS,
			)
		);
	}

	/**
	 * Change a caption.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function update( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$short = $repo->find( (int) $request->get_param( 'id' ), get_current_user_id() );

		if ( null === $short ) {
			return $this->not_found();
		}

		if ( ! $this->may_edit( $short ) ) {
			return $this->forbidden();
		}

		if ( null !== $request->get_param( 'description' ) ) {
			$description = $this->clamp( (string) $request->get_param( 'description' ), self::MAX_DESCRIPTION );
			$repo->set_description( (int) $short['id'], $description );

			// An edit replaces the caption, so it replaces who it names too.
			$this->notify_mentions( $repo, (int) $short['id'], 0, get_current_user_id(), $description );
		}

		$repo->set_settings(
			(int) $short['id'],
			array_intersect_key(
				$request->get_params(),
				array_flip( array( 'privacy', 'allow_comments', 'allow_stitch', 'allow_download', 'cover_text', 'publish_at' ) )
			)
		);

		$fresh = $repo->find( (int) $short['id'], get_current_user_id() );
		$items = $this->payloads( array( $fresh ?? $short ), $repo, get_current_user_id() );

		return new WP_REST_Response( $items[0] );
	}

	/**
	 * Delete a video, with its stored objects.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function destroy( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$short = $repo->find( (int) $request->get_param( 'id' ), get_current_user_id() );

		if ( null === $short ) {
			return $this->not_found();
		}

		if ( ! $this->may_edit( $short ) ) {
			return $this->forbidden();
		}

		$this->remove( $short, $repo );

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/* ── Uploading ───────────────────────────────────────────────────── */

	/**
	 * Sign the parts of a direct upload.
	 *
	 * The slug is decided here rather than by the phone: it is the file name
	 * in the bucket and the address of the video, and neither is the client's
	 * to choose.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function begin_upload( WP_REST_Request $request ) {
		$settings = StorageSettings::load();
		if ( ! $settings->is_configured() ) {
			return new WP_Error(
				'animeh_storage_unconfigured',
				__( 'Depolama ayarlanmamış.', 'animeh' ),
				array( 'status' => 409 )
			);
		}

		$size = (int) $request->get_param( 'size' );
		if ( $size <= 0 ) {
			return new WP_Error( 'animeh_bad_size', __( 'Dosya boyutu geçersiz.', 'animeh' ), array( 'status' => 400 ) );
		}

		if ( $size > self::MAX_VIDEO_BYTES ) {
			return new WP_Error(
				'animeh_video_too_large',
				sprintf(
					/* translators: %d: megabytes */
					__( 'Video en fazla %d MB olabilir.', 'animeh' ),
					(int) ( self::MAX_VIDEO_BYTES / 1024 / 1024 )
				),
				array( 'status' => 413 )
			);
		}

		$extension = strtolower( (string) pathinfo( (string) $request->get_param( 'filename' ), PATHINFO_EXTENSION ) );
		// An extension the list does not know is stored as an mp4, which is
		// what StorageKey has always done; what matters is that the type
		// written to the bucket comes from this list and not from the phone.
		if ( ! isset( self::VIDEO_TYPES[ $extension ] ) ) {
			$extension = 'mp4';
		}
		$content_type = self::VIDEO_TYPES[ $extension ];

		$user_id = get_current_user_id();
		$repo    = new ShortsRepository();

		$limited = $this->upload_quota( $user_id, $repo );
		if ( is_wp_error( $limited ) ) {
			return $limited;
		}

		$slug = $repo->unique_slug( (string) $request->get_param( 'description' ), $user_id );
		$key  = StorageKey::tok_video(
			$user_id,
			$this->creator_name( $user_id ),
			$slug,
			$extension
		);

		// Small parts on purpose. The default is sized for a two-gigabyte
		// episode and made a whole short video one part — one PUT on one
		// connection, which is not a phone's uplink's worth of bandwidth and
		// cannot be sent in parallel at all. At the S3 minimum a short becomes
		// several parts, the app sends four at a time, and the bar moves.
		$result = ( new B2Client( $settings ) )->create_multipart_upload(
			$key,
			$size,
			$content_type,
			B2Client::MIN_PART_BYTES
		);

		if ( is_wp_error( $result ) ) {
			return $result;
		}

		$this->count_upload_start( $user_id );

		$result['slug'] = $slug;

		return new WP_REST_Response( $result, 201 );
	}

	/**
	 * Finish the upload and record the row.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function complete_upload( WP_REST_Request $request ) {
		$settings = StorageSettings::load();
		if ( ! $settings->is_configured() ) {
			return new WP_Error(
				'animeh_storage_unconfigured',
				__( 'Depolama ayarlanmamış.', 'animeh' ),
				array( 'status' => 409 )
			);
		}

		$user_id = get_current_user_id();
		$key     = (string) $request->get_param( 'key' );

		// The key has to be inside this account's own folder. Without this
		// check a signed-in user could finish an upload into anybody's prefix
		// simply by sending a different key back.
		$prefix = StorageKey::tok_prefix( $user_id, $this->creator_name( $user_id ) ) . '/';
		if ( 0 !== strpos( $key, $prefix ) ) {
			return $this->forbidden();
		}

		$duration = (int) $request->get_param( 'duration_ms' );
		if ( $duration > self::MAX_DURATION_SECONDS * 1000 ) {
			return new WP_Error(
				'animeh_video_too_long',
				sprintf(
					/* translators: %d: seconds */
					__( 'Video en fazla %d saniye olabilir.', 'animeh' ),
					self::MAX_DURATION_SECONDS
				),
				array( 'status' => 422 )
			);
		}

		$parts = $this->normalise_parts( (array) $request->get_param( 'parts' ) );
		if ( array() === $parts ) {
			return new WP_Error( 'animeh_no_parts', __( 'Yükleme parçaları eksik.', 'animeh' ), array( 'status' => 400 ) );
		}

		$repo = new ShortsRepository();

		// Checked again at the end: sessions opened before the limit was hit
		// could otherwise all be finished afterwards.
		$limited = $this->publish_quota( $user_id, $repo );
		if ( is_wp_error( $limited ) ) {
			return $limited;
		}

		$client   = new B2Client( $settings );
		$finished = $client->complete_multipart_upload( $key, (string) $request->get_param( 'upload_id' ), $parts );

		if ( is_wp_error( $finished ) ) {
			return $finished;
		}

		// The part URLs carry no length, so the size announced when signing
		// proves nothing. The bucket's own figure decides.
		$stored = $client->object_size( $key );
		if ( is_wp_error( $stored ) ) {
			$client->delete_object( $key );

			return $stored;
		}
		if ( $stored <= 0 || $stored > self::MAX_VIDEO_BYTES ) {
			$client->delete_object( $key );

			return new WP_Error(
				'animeh_video_too_large',
				sprintf(
					/* translators: %d: megabytes */
					__( 'Video en fazla %d MB olabilir.', 'animeh' ),
					(int) ( self::MAX_VIDEO_BYTES / 1024 / 1024 )
				),
				array( 'status' => 413 )
			);
		}

		$description = $this->clamp( (string) $request->get_param( 'description' ), self::MAX_DESCRIPTION );

		// A scheduled video is recorded now and opened later. Both bounds are
		// deliberate: sooner than ten minutes and the app's own upload time
		// makes the promise a lie; further than thirty days and nobody
		// remembers what they scheduled.
		$publish_at = null;
		$wanted     = trim( (string) $request->get_param( 'publish_at' ) );

		if ( '' !== $wanted ) {
			$parsed = $this->parse_publish_at( $wanted );

			if ( is_wp_error( $parsed ) ) {
				return $parsed;
			}

			$publish_at = $parsed;
		}

		// A slug that got taken between signing and finishing — two uploads in
		// the same second — would fail the unique key, so it is checked again
		// rather than trusted from the first call.
		$slug = (string) $request->get_param( 'slug' );
		if ( '' === $slug || $repo->slug_taken( $slug ) ) {
			$slug = $repo->unique_slug( $description, $user_id );
		}

		$sound_id = (int) $request->get_param( 'sound_id' );

		if ( $sound_id > 0 ) {
			$sound = $repo->sound( $sound_id );

			if ( null === $sound ) {
				$sound_id = 0;
			} elseif ( (int) $sound['origin_short_id'] > 0 && null === $repo->find( (int) $sound['origin_short_id'], $user_id ) ) {
				// The sound is played from a video. If that video has since gone
				// private or the pair is blocked, reusing the sound would hand the
				// audio out through the back door.
				return new WP_Error(
					'SOUND_OFF',
					__( 'Bu sesin kaynağı artık kullanılamıyor.', 'animeh' ),
					array( 'status' => 403 )
				);
			}
		}

		$stitch_of = (int) $request->get_param( 'stitch_of' );

		if ( $stitch_of > 0 ) {
			$source = $repo->find( $stitch_of, $user_id );

			if ( null === $source || empty( $source['allow_stitch'] ) ) {
				return new WP_Error(
					'STITCH_OFF',
					__( 'Bu video dikişe izin vermiyor.', 'animeh' ),
					array( 'status' => 403 )
				);
			}
		}

		if ( 0 === $sound_id ) {
			// Every video brings a sound with it, so the sound page has
			// something to show from the first upload rather than only once
			// somebody reuses one.
			$title = $this->clamp( (string) $request->get_param( 'sound_title' ), 191 );

			if ( '' === $title ) {
				$title = __( 'Orijinal ses', 'animeh' );
			}

			$sound_id = $repo->create_sound( $title, $this->creator_name( $user_id ), $user_id );
		}

		$id = $repo->create(
			array(
				'user_id'     => $user_id,
				'slug'        => $slug,
				'description' => $description,
				'storage_key' => $key,
				'sound_id'    => $sound_id,
				'duration_ms' => $duration,
				'width'       => (int) $request->get_param( 'width' ),
				'height'      => (int) $request->get_param( 'height' ),
				'size_bytes'  => $stored,
				'mime'        => self::VIDEO_TYPES[ strtolower( (string) pathinfo( $key, PATHINFO_EXTENSION ) ) ] ?? 'video/mp4',
				'published'   => true,
				'adult'       => (bool) $request->get_param( 'adult' ),
				'fit_mode'    => (string) $request->get_param( 'fit_mode' ),
				'publish_at'  => null === $publish_at ? '' : $publish_at,
				'stitch_of'   => $stitch_of,
			)
		);

		if ( is_wp_error( $id ) ) {
			// The bytes are already in the bucket and now nothing points at
			// them, so they go rather than sit there being billed for.
			$client->delete_object( $key );

			return $id;
		}

		if ( $sound_id > 0 ) {
			$repo->attach_sound( $sound_id, $id );
		}

		$this->notify_mentions( $repo, (int) $id, 0, $user_id, $description );

		$short = $repo->find( $id, $user_id );
		$items = $this->payloads( array( $short ), $repo, $user_id );

		return new WP_REST_Response( $items[0], 201 );
	}

	/**
	 * Refuse a new upload session past either daily limit.
	 *
	 * @param int               $user_id Account.
	 * @param ShortsRepository  $repo    Repository.
	 * @return true|WP_Error
	 */
	private function upload_quota( int $user_id, ShortsRepository $repo ) {
		$published = $this->publish_quota( $user_id, $repo );
		if ( is_wp_error( $published ) ) {
			return $published;
		}

		if ( Permissions::current_user_can_manage() ) {
			return true;
		}

		if ( (int) get_transient( $this->start_counter_key( $user_id ) ) >= self::MAX_UPLOAD_STARTS_PER_DAY ) {
			return $this->quota_error();
		}

		return true;
	}

	/**
	 * Refuse publishing past the daily video limit. Managers are exempt.
	 *
	 * @param int              $user_id Account.
	 * @param ShortsRepository $repo    Repository.
	 * @return true|WP_Error
	 */
	private function publish_quota( int $user_id, ShortsRepository $repo ) {
		if ( Permissions::current_user_can_manage() ) {
			return true;
		}

		$since = gmdate( 'Y-m-d H:i:s', time() - DAY_IN_SECONDS );
		if ( $repo->count_since( $user_id, $since ) >= self::MAX_UPLOADS_PER_DAY ) {
			return $this->quota_error();
		}

		return true;
	}

	/**
	 * Count one opened upload session against today's allowance.
	 *
	 * @param int $user_id Account.
	 */
	private function count_upload_start( int $user_id ): void {
		$key = $this->start_counter_key( $user_id );
		set_transient( $key, (int) get_transient( $key ) + 1, DAY_IN_SECONDS );
	}

	/**
	 * The transient holding today's session count for an account.
	 *
	 * @param int $user_id Account.
	 */
	private function start_counter_key( int $user_id ): string {
		return 'animeh_tok_starts_' . $user_id . '_' . gmdate( 'Ymd' );
	}

	/**
	 * The answer for an account that has used its day.
	 */
	private function quota_error(): WP_Error {
		return new WP_Error(
			'animeh_upload_quota',
			sprintf(
				/* translators: %d: videos per day */
				__( 'Bugünlük yükleme sınırına ulaştın (günde %d video). Yarın tekrar dene.', 'animeh' ),
				self::MAX_UPLOADS_PER_DAY
			),
			array( 'status' => 429 )
		);
	}

	/**
	 * Store a cover frame for a video.
	 *
	 * Small enough to come through the server as a raw body, unlike the video.
	 * The phone grabs a frame and sends it; there is nothing to decode here.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function upload_cover( WP_REST_Request $request ) {
		$settings = StorageSettings::load();
		if ( ! $settings->is_configured() ) {
			return new WP_Error(
				'animeh_storage_unconfigured',
				__( 'Depolama ayarlanmamış.', 'animeh' ),
				array( 'status' => 409 )
			);
		}

		$repo  = new ShortsRepository();
		$short = $repo->find( (int) $request->get_param( 'id' ), get_current_user_id() );

		if ( null === $short ) {
			return $this->not_found();
		}

		if ( ! $this->may_edit( $short ) ) {
			return $this->forbidden();
		}

		$body = $request->get_body();
		$size = strlen( $body );

		if ( 0 === $size ) {
			return new WP_Error( 'animeh_empty_image', __( 'Görsel boş.', 'animeh' ), array( 'status' => 400 ) );
		}

		if ( $size > self::MAX_COVER_BYTES ) {
			return new WP_Error(
				'animeh_image_too_large',
				__( 'Kapak en fazla 2 MB olabilir.', 'animeh' ),
				array( 'status' => 413 )
			);
		}

		// The bytes decide, not the header: a script renamed to .jpg must not
		// be stored as an image.
		if ( 0 !== strncmp( $body, "\xFF\xD8\xFF", 3 ) ) {
			return new WP_Error(
				'animeh_bad_image',
				__( 'Kapak JPEG olmalı.', 'animeh' ),
				array( 'status' => 415 )
			);
		}

		$key = StorageKey::tok_cover(
			(int) $short['user_id'],
			$this->creator_name( (int) $short['user_id'] ),
			(string) $short['slug']
		);

		$stored = ( new B2Client( $settings ) )->put_object( $key, $body, 'image/jpeg' );
		if ( is_wp_error( $stored ) ) {
			return $stored;
		}

		global $wpdb;
		$wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			\Animeh\Storage\ShortsSchema::shorts(),
			array( 'thumb_key' => $key ),
			array( 'id' => (int) $short['id'] )
		);

		$fresh = $repo->find( (int) $short['id'], get_current_user_id() );
		$items = $this->payloads( array( $fresh ?? $short ), $repo, get_current_user_id() );

		return new WP_REST_Response( $items[0] );
	}

	/* ── Reactions ───────────────────────────────────────────────────── */

	/**
	 * Like a video.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function like( WP_REST_Request $request ) {
		return $this->react( $request, 'like' );
	}

	/**
	 * Remove a like.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function unlike( WP_REST_Request $request ) {
		return $this->react( $request, 'unlike' );
	}

	/**
	 * Save a video.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function save( WP_REST_Request $request ) {
		return $this->react( $request, 'save' );
	}

	/**
	 * Unsave a video.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function unsave( WP_REST_Request $request ) {
		return $this->react( $request, 'unsave' );
	}

	/**
	 * Count a view.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function view( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$short = $repo->find( (int) $request->get_param( 'id' ), get_current_user_id() );

		if ( null === $short ) {
			return $this->not_found();
		}

		$repo->record_view( (int) $short['id'], get_current_user_id() );

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/* ── Comments ────────────────────────────────────────────────────── */

	/**
	 * A page of comments, or of replies under one.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function comments( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$short = $repo->find( (int) $request->get_param( 'id' ), get_current_user_id() );

		if ( null === $short ) {
			return $this->not_found();
		}

		$rows = $repo->comments(
			(int) $short['id'],
			(int) $request->get_param( 'parent' ),
			(int) $request->get_param( 'per_page' ),
			(int) $request->get_param( 'offset' ),
			'new' === (string) $request->get_param( 'sort' ) ? 'new' : 'top'
		);

		return new WP_REST_Response(
			array(
				'items'            => $this->comment_payloads( $rows, $repo, get_current_user_id() ),
				'total'            => (int) $short['comment_count'],
				'comments_enabled' => ! empty( $short['allow_comments'] ),
			)
		);
	}

	/**
	 * Post a comment.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function add_comment( WP_REST_Request $request ) {
		$repo    = new ShortsRepository();
		$user_id = get_current_user_id();
		$owner   = $repo->short_owner( (int) $request->get_param( 'id' ) );

		// Checked before find(): find() hides a blocked creator's video as a
		// 404, and the plan wants a block to say so plainly.
		if ( $owner > 0 && $user_id > 0 && $repo->blocked_between( $user_id, $owner ) ) {
			return new WP_Error(
				'BLOCKED',
				__( 'Bu hesapla etkileşim kuramazsın.', 'animeh' ),
				array( 'status' => 403 )
			);
		}

		$short = $repo->find( (int) $request->get_param( 'id' ), $user_id );

		if ( null === $short || empty( $short['published'] ) ) {
			return $this->not_found();
		}

		if ( empty( $short['allow_comments'] ) ) {
			return new WP_Error(
				'animeh_comments_off',
				__( 'Bu videoda yorumlar kapalı.', 'animeh' ),
				array( 'status' => 403 )
			);
		}

		$body = trim( $this->clamp( (string) $request->get_param( 'body' ), self::MAX_COMMENT ) );
		if ( '' === $body ) {
			return new WP_Error( 'animeh_empty_comment', __( 'Yorum boş olamaz.', 'animeh' ), array( 'status' => 400 ) );
		}

		$id = $repo->add_comment( (int) $short['id'], $user_id, $body, (int) $request->get_param( 'parent' ) );
		if ( is_wp_error( $id ) ) {
			return $id;
		}

		// Who was named in it. A block between the two is handled inside the
		// repository, so a mention is never a way around one.
		$this->notify_mentions( $repo, (int) $short['id'], (int) $id, $user_id, $body );

		// The creator hears about it, unless the creator is the one typing.
		if ( (int) $short['user_id'] !== $user_id ) {
			$this->notify(
				array( (int) $short['user_id'] ),
				__( 'Yeni yorum', 'animeh' ),
				sprintf(
					/* translators: %s: display name */
					__( '%s videona yorum yaptı.', 'animeh' ),
					$this->creator_name( $user_id )
				),
				array(
					'type'     => 'short_comment',
					'short_id' => (string) $short['id'],
				)
			);
		}

		$comment = $repo->comment( $id );
		$items   = $this->comment_payloads( array( $comment ), $repo, $user_id );

		return new WP_REST_Response( $items[0], 201 );
	}

	/**
	 * Delete a comment.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function delete_comment( WP_REST_Request $request ) {
		$repo    = new ShortsRepository();
		$comment = $repo->comment( (int) $request->get_param( 'id' ) );

		if ( null === $comment ) {
			return $this->not_found();
		}

		$short   = $repo->find( (int) $comment['short_id'], get_current_user_id() );
		$user_id = get_current_user_id();

		// Its author, the video's creator, or a moderator. The middle one is
		// the point: a creator has to be able to clear their own comments.
		$allowed = (int) $comment['user_id'] === $user_id
			|| ( null !== $short && (int) $short['user_id'] === $user_id )
			|| Permissions::current_user_can_manage();

		if ( ! $allowed ) {
			return $this->forbidden();
		}

		$repo->delete_comment( (int) $comment['id'] );

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/**
	 * Like a comment.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function like_comment( WP_REST_Request $request ) {
		return $this->react_comment( $request, true );
	}

	/**
	 * Remove the like.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function unlike_comment( WP_REST_Request $request ) {
		return $this->react_comment( $request, false );
	}

	/* ── Pages ───────────────────────────────────────────────────────── */

	/**
	 * Everything under one hashtag.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function tag_page( WP_REST_Request $request ): WP_REST_Response {
		$repo   = new ShortsRepository();
		$tag    = (string) $request->get_param( 'tag' );
		$viewer = get_current_user_id();

		$summary = $repo->tag_summary( $tag, $viewer );
		$rows    = $repo->by_tag( $tag, (int) $request->get_param( 'per_page' ), (int) $request->get_param( 'offset' ), $viewer );

		return new WP_REST_Response(
			array(
				'tag'   => $summary['tag'],
				'key'   => $summary['key'],
				'count' => $summary['count'],
				'items' => $this->payloads( $rows, $repo, $viewer ),
			)
		);
	}

	/**
	 * The most used tags.
	 */
	public function trending_tags(): WP_REST_Response {
		return new WP_REST_Response( array( 'items' => ( new ShortsRepository() )->trending_tags( 20, get_current_user_id() ) ) );
	}

	/**
	 * Everything using one sound.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function sound_page( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$sound = $repo->sound( (int) $request->get_param( 'id' ) );

		if ( null === $sound ) {
			return $this->not_found();
		}

		$rows = $repo->by_sound(
			(int) $sound['id'],
			(int) $request->get_param( 'per_page' ),
			(int) $request->get_param( 'offset' )
		);

		return new WP_REST_Response(
			array(
				'sound' => $this->sound_payload( $sound, $repo ),
				'items' => $this->payloads( $rows, $repo, get_current_user_id() ),
			)
		);
	}

	/**
	 * Give a sound a new name.
	 *
	 * Only the account the sound came from may, or a moderator: a sound is
	 * named on every video that uses it, so renaming somebody else's would be
	 * writing on their work.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function rename_sound( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$sound = $repo->sound( (int) $request->get_param( 'id' ) );

		if ( null === $sound ) {
			return $this->not_found();
		}

		if ( ! $this->may_rename( $sound ) ) {
			return $this->forbidden();
		}

		$title = $this->clamp( trim( (string) $request->get_param( 'title' ) ), self::MAX_SOUND_TITLE );

		if ( '' === $title ) {
			return new WP_Error( 'VALIDATION_ERROR', __( 'Sese bir ad ver.', 'animeh' ), array( 'status' => 400 ) );
		}

		$repo->rename_sound( (int) $sound['id'], $title );

		$sound['title'] = $title;

		return new WP_REST_Response( array( 'sound' => $this->sound_payload( $sound, $repo ) ) );
	}

	/**
	 * Longest sound name, in characters.
	 */
	private const MAX_SOUND_TITLE = 80;

	/**
	 * Whether the current account may rename a sound.
	 *
	 * @param array<string, mixed> $sound Sound row.
	 */
	private function may_rename( array $sound ): bool {
		$user_id = get_current_user_id();

		return ( $user_id > 0 && (int) $sound['created_by'] === $user_id )
			|| current_user_can( Permissions::MODERATE )
			|| Permissions::current_user_can_manage();
	}

	/**
	 * One creator's page.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function creator( WP_REST_Request $request ) {
		$target = (int) $request->get_param( 'id' );
		$user   = get_userdata( $target );

		if ( ! $user instanceof WP_User ) {
			return $this->not_found();
		}

		$repo    = new ShortsRepository();
		$viewer  = get_current_user_id();
		$rows    = $repo->by_user( $target, (int) $request->get_param( 'per_page' ), (int) $request->get_param( 'offset' ) );

		return new WP_REST_Response(
			array(
				'creator'   => $this->creator_payload( $target ),
				'stats'     => $repo->stats( $target ),
				'following' => $repo->follows( $viewer, $target ),
				'is_self'   => $viewer === $target,
				'items'     => $this->payloads( $rows, $repo, $viewer ),
			)
		);
	}

	/**
	 * One account's public playlists.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function user_playlists( WP_REST_Request $request ) {
		$target = (int) $request->get_param( 'id' );

		if ( ! get_userdata( $target ) instanceof WP_User ) {
			return $this->not_found();
		}

		$items = array();

		foreach ( ( new ShortsLibraryRepository() )->playlists_by_user( $target ) as $row ) {
			$items[] = array(
				'id'         => (int) $row['id'],
				'name'       => (string) $row['name'],
				'created_at' => (string) $row['created_at'],
			);
		}

		return new WP_REST_Response( array( 'items' => $items ) );
	}

	/**
	 * Follow somebody.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function follow( WP_REST_Request $request ) {
		$target = (int) $request->get_param( 'id' );
		$viewer = get_current_user_id();

		if ( $target === $viewer ) {
			return new WP_Error(
				'animeh_follow_self',
				__( 'Kendini takip edemezsin.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		if ( ! get_userdata( $target ) instanceof WP_User ) {
			return $this->not_found();
		}

		$repo = new ShortsRepository();

		// A block is a wall in both directions: neither side follows the other.
		if ( $repo->blocked_between( $viewer, $target ) ) {
			return new WP_Error(
				'BLOCKED',
				__( 'Bu hesapla etkileşim kuramazsın.', 'animeh' ),
				array( 'status' => 403 )
			);
		}

		$changed = $repo->follow( $viewer, $target );

		if ( $changed ) {
			$this->notify(
				array( $target ),
				__( 'Yeni takipçi', 'animeh' ),
				sprintf(
					/* translators: %s: display name */
					__( '%s seni takip etmeye başladı.', 'animeh' ),
					$this->creator_name( $viewer )
				),
				array(
					'type'    => 'short_follow',
					'user_id' => (string) $viewer,
				)
			);
		}

		return new WP_REST_Response(
			array(
				'following' => true,
				'stats'     => $repo->stats( $target ),
			)
		);
	}

	/**
	 * Stop following.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function unfollow( WP_REST_Request $request ): WP_REST_Response {
		$repo   = new ShortsRepository();
		$target = (int) $request->get_param( 'id' );

		$repo->unfollow( get_current_user_id(), $target );

		return new WP_REST_Response(
			array(
				'following' => false,
				'stats'     => $repo->stats( $target ),
			)
		);
	}

	/**
	 * Videos, creators, tags and sounds matching a phrase.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function search( WP_REST_Request $request ): WP_REST_Response {
		$repo   = new ShortsRepository();
		$query  = (string) $request->get_param( 'q' );
		$type   = (string) $request->get_param( 'type' );
		$offset = (int) $request->get_param( 'offset' );
		$viewer = get_current_user_id();

		$out = array(
			'videos'   => array(),
			'tags'     => array(),
			'sounds'   => array(),
			'creators' => array(),
		);

		if ( 'top' === $type || 'videos' === $type ) {
			$out['videos'] = $this->payloads( $repo->search( $query, 20, $offset, $viewer ), $repo, $viewer );
		}

		if ( 'top' === $type || 'tags' === $type ) {
			$out['tags'] = $repo->search_tags( $query, 20, $viewer );
		}

		if ( 'top' === $type || 'sounds' === $type ) {
			foreach ( $repo->search_sounds( $query ) as $sound ) {
				$out['sounds'][] = $this->sound_payload( $sound, $repo );
			}
		}

		if ( 'top' === $type || 'creators' === $type ) {
			foreach ( $this->search_users( $query ) as $user_id ) {
				$out['creators'][] = array(
					'creator' => $this->creator_payload( $user_id ),
					'stats'   => $repo->stats( $user_id ),
				);
			}
		}

		return new WP_REST_Response( $out );
	}

	/* ── Mine ────────────────────────────────────────────────────────── */

	/**
	 * The signed-in account's own videos, published or not.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function mine( WP_REST_Request $request ): WP_REST_Response {
		$repo    = new ShortsRepository();
		$user_id = get_current_user_id();

		$rows = $repo->by_user(
			$user_id,
			(int) $request->get_param( 'per_page' ),
			(int) $request->get_param( 'offset' ),
			true
		);

		return new WP_REST_Response( array( 'items' => $this->payloads( $rows, $repo, $user_id ) ) );
	}

	/**
	 * The signed-in account's saved videos.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function saved( WP_REST_Request $request ): WP_REST_Response {
		$repo    = new ShortsRepository();
		$user_id = get_current_user_id();

		$rows = $repo->saved_by( $user_id, (int) $request->get_param( 'per_page' ), (int) $request->get_param( 'offset' ) );

		return new WP_REST_Response( array( 'items' => $this->payloads( $rows, $repo, $user_id ) ) );
	}

	/**
	 * The AnimehTok stat block.
	 */
	public function stats(): WP_REST_Response {
		$user_id = get_current_user_id();

		return new WP_REST_Response(
			array(
				'stats'   => ( new ShortsRepository() )->stats( $user_id ),
				'creator' => $this->creator_payload( $user_id ),
			)
		);
	}

	/**
	 * The bell: everything somebody else did to you.
	 *
	 * `unread` is counted against the moment the bell was last opened, kept in
	 * user meta. That one timestamp is the whole of the read state: there is
	 * nothing per-row to keep in step, and a notification that arrives while
	 * the list is open is simply newer than the mark.
	 */
	public function notifications( ?WP_REST_Request $request = null ): WP_REST_Response {
		$user_id = get_current_user_id();
		$repo    = new ShortsRepository();

		$kind = null === $request ? 'all' : (string) ( $request->get_param( 'kind' ) ?? 'all' );

		$rows = $repo->notifications( $user_id, 40, $kind );
		$seen = (string) get_user_meta( $user_id, self::SEEN_META, true );

		$people = array();
		$unread = 0;
		$items  = array();

		foreach ( $rows as $row ) {
			$actor = (int) $row['actor_id'];

			if ( ! isset( $people[ $actor ] ) ) {
				$people[ $actor ] = $this->creator_payload( $actor );
			}

			$at   = (string) $row['created_at'];
			$fresh = '' === $seen || strcmp( $at, $seen ) > 0;

			if ( $fresh ) {
				++$unread;
			}

			$items[] = array(
				'kind'       => (string) $row['kind'],
				'actor'      => $people[ $actor ],
				'short_id'   => (int) $row['short_id'],
				'body'       => $this->clamp( (string) $row['body'], 140 ),
				'created_at' => $at,
				'unread'     => $fresh,
			);
		}

		return new WP_REST_Response( array( 'items' => $items, 'unread' => $unread ) );
	}

	/** Opening the bell is what marks it read. */
	public function mark_seen(): WP_REST_Response {
		update_user_meta( get_current_user_id(), self::SEEN_META, current_time( 'mysql', true ) );

		return new WP_REST_Response( array( 'unread' => 0 ) );
	}

	/** What this account's AnimehTok profile says. */
	public function my_profile(): WP_REST_Response {
		$user_id = get_current_user_id();

		return new WP_REST_Response(
			array_merge(
				$this->creator_payload( $user_id ),
				array(
					'liked_public'  => $this->meta_flag( $user_id, 'animeh_tok_liked_public', true ),
					'profile_views' => $this->meta_flag( $user_id, 'animeh_tok_profile_views', true ),
				)
			)
		);
	}

	/**
	 * A yes/no user meta, with an explicit default for "never set".
	 *
	 * `get_user_meta()` answers '' both for "never set" and for "stored as the
	 * empty string", and those two need different answers here.
	 *
	 * @param int    $user_id  Account.
	 * @param string $key      Meta key.
	 * @param bool   $fallback What an unset flag means.
	 */
	private function meta_flag( int $user_id, string $key, bool $fallback ): bool {
		$value = get_user_meta( $user_id, $key, true );

		if ( '' === $value || null === $value || false === $value ) {
			return $fallback;
		}

		return in_array( (string) $value, array( '1', 'true' ), true );
	}

	/**
	 * Change the bio and the link under it.
	 *
	 * The link is the part worth being careful about: it is shown to everyone
	 * who opens the profile and tapped by some of them. Only http and https
	 * survive — `javascript:` and `intent:` in a profile field are how a
	 * profile field becomes an attack — and anything that is not a URL at all
	 * is stored as nothing rather than as text pretending to be one.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function save_profile( WP_REST_Request $request ): WP_REST_Response {
		$user_id = get_current_user_id();

		$bio = $this->clamp( wp_strip_all_tags( (string) $request->get_param( 'bio' ) ), self::MAX_BIO );

		update_user_meta( $user_id, self::BIO_META, $bio );
		update_user_meta( $user_id, self::LINK_META, self::safe_link( (string) $request->get_param( 'link' ) ) );

		// Absent means "leave it as it is": an old app that never sends these
		// must not silently switch the flags back on.
		if ( null !== $request->get_param( 'liked_public' ) ) {
			update_user_meta( $user_id, 'animeh_tok_liked_public', rest_sanitize_boolean( $request->get_param( 'liked_public' ) ) ? '1' : '0' );
		}

		if ( null !== $request->get_param( 'profile_views' ) ) {
			update_user_meta( $user_id, 'animeh_tok_profile_views', rest_sanitize_boolean( $request->get_param( 'profile_views' ) ) ? '1' : '0' );
		}

		return $this->my_profile();
	}

	/**
	 * A link that can be shown to strangers, or nothing.
	 *
	 * @param string $value As typed.
	 */
	public static function safe_link( string $value ): string {
		$value = trim( $value );

		if ( '' === $value ) {
			return '';
		}

		// A bare domain is what people type; it is a URL they meant, so it is
		// completed rather than refused.
		if ( 1 !== preg_match( '#^[a-z][a-z0-9+.-]*:#i', $value ) ) {
			$value = 'https://' . ltrim( $value, '/' );
		}

		$parts = wp_parse_url( $value );
		$scheme = strtolower( (string) ( $parts['host'] ?? '' ) === '' ? '' : ( $parts['scheme'] ?? '' ) );

		if ( 'http' !== $scheme && 'https' !== $scheme ) {
			return '';
		}

		$clean = esc_url_raw( $value, array( 'http', 'https' ) );

		return mb_substr( (string) $clean, 0, self::MAX_LINK, 'UTF-8' );
	}

	/* ── Moderation ──────────────────────────────────────────────────── */

	/**
	 * Everything, newest first, for a moderator.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function admin_index( WP_REST_Request $request ): WP_REST_Response {
		global $wpdb;

		$repo   = new ShortsRepository();
		$table  = \Animeh\Storage\ShortsSchema::shorts();
		$limit  = max( 1, min( (int) $request->get_param( 'per_page' ), ShortsRepository::MAX_PER_PAGE ) );
		$offset = (int) $request->get_param( 'offset' );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT * FROM {$table} ORDER BY created_at DESC, id DESC LIMIT %d OFFSET %d",
				$limit,
				$offset
			),
			ARRAY_A
		);

		$total = (int) $wpdb->get_var( "SELECT COUNT(*) FROM {$table}" ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery

		return new WP_REST_Response(
			array(
				'items' => $this->payloads( is_array( $rows ) ? $rows : array(), $repo, get_current_user_id() ),
				'total' => $total,
			)
		);
	}

	/**
	 * Take a video down.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function admin_delete( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$short = $repo->find( (int) $request->get_param( 'id' ), get_current_user_id() );

		if ( null === $short ) {
			return $this->not_found();
		}

		$this->remove( $short, $repo );

		( new LogRepository() )->error(
			'MODERATION',
			'AnimehTok videosu kaldırıldı',
			array(
				'short_id' => (int) $short['id'],
				'user_id'  => (int) $short['user_id'],
				'by'       => get_current_user_id(),
			)
		);

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/* ── Payloads ────────────────────────────────────────────────────── */

	/**
	 * Rows as the app wants them, with the viewer's relation to each.
	 *
	 * Public because the library and report controllers batch-build the same
	 * `ShortDto` from their own queries; one presenter keeps the shape single.
	 *
	 * @param array<int, array<string, mixed>|null> $rows    Short rows.
	 * @param ShortsRepository                      $repo    Repository.
	 * @param int                                   $user_id Viewer.
	 * @return array<int, array<string, mixed>>
	 */
	public function payloads( array $rows, ShortsRepository $repo, int $user_id ): array {
		$rows = array_values( array_filter( $rows, 'is_array' ) );
		if ( array() === $rows ) {
			return array();
		}

		$ids      = array();
		$creators = array();
		$sounds   = array();

		foreach ( $rows as $row ) {
			$ids[]      = (int) $row['id'];
			$creators[] = (int) $row['user_id'];

			if ( (int) $row['sound_id'] > 0 ) {
				$sounds[] = (int) $row['sound_id'];
			}
		}

		// Six queries for the whole page, whatever its length.
		//
		// This loop used to run one query per video for the sound, one for the
		// tags, one for the follow and one more for the video a sound is played
		// from — plus a signature for each URL and another for each creator's
		// avatar. Ten videos was fifty queries and forty HMACs before the phone
		// had been handed a single byte of video, and that delay sat in front of
		// a feed whose whole promise is that the next thing is already there.
		$relations = $repo->relations( $ids, $user_id );
		$tags      = $repo->tags_for( $ids );
		$following = $repo->following_among( $creators, $user_id );
		$sound_map = $repo->sounds_for( $sounds );

		// A sound is played from a video, so those are fetched together too.
		$origins = array();
		foreach ( $sound_map as $sound ) {
			if ( (int) $sound['origin_short_id'] > 0 ) {
				$origins[] = (int) $sound['origin_short_id'];
			}
		}

		$origin_map = $repo->find_many( $origins );

		// A stitched video names the one it answers, so the app can show
		// "dikiş: @creator" without a second request per card.
		$stitch_ids = array();
		foreach ( $rows as $row ) {
			if ( (int) ( $row['stitch_of'] ?? 0 ) > 0 ) {
				$stitch_ids[] = (int) $row['stitch_of'];
			}
		}

		$stitch_map = $repo->find_many( $stitch_ids );

		$settings = StorageSettings::load();
		$client   = $settings->is_configured() ? new B2Client( $settings ) : null;

		// One creator appears on several videos in a feed; their name and
		// avatar are resolved once each.
		$people = array();

		$out = array();
		foreach ( $rows as $row ) {
			$id       = (int) $row['id'];
			$creator  = (int) $row['user_id'];
			$sound_id = (int) $row['sound_id'];
			$sound    = $sound_map[ $sound_id ] ?? null;

			if ( ! isset( $people[ $creator ] ) ) {
				$people[ $creator ] = $this->creator_payload( $creator );
			}

			$out[] = array(
				'id'            => $id,
				'slug'          => (string) $row['slug'],
				'description'   => (string) $row['description'],
				'tags'          => $tags[ $id ] ?? array(),
				'video_url'     => $this->url_for( (string) $row['storage_key'], $settings, $client ),
				'cover_url'     => $this->url_for( (string) $row['thumb_key'], $settings, $client ),
				'duration_ms'   => (int) $row['duration_ms'],
				'width'         => (int) $row['width'],
				'height'        => (int) $row['height'],
				// Rows written before this column existed read as '', which
				// folds to 'original' — the mode that shows the whole frame.
				'fit_mode'      => ShortsRepository::fit_mode( $row['fit_mode'] ?? '' ),
				'adult'         => (bool) (int) $row['adult'],
				'published'     => (bool) (int) $row['published'],
				'view_count'    => (int) $row['view_count'],
				'like_count'    => (int) $row['like_count'],
				'comment_count' => (int) $row['comment_count'],
				'save_count'    => (int) $row['save_count'],
				'liked'         => isset( $relations['liked'][ $id ] ),
				'saved'         => isset( $relations['saved'][ $id ] ),
				'created_at'    => (string) $row['created_at'],
				'creator'       => $people[ $creator ],
				'following'     => isset( $following[ $creator ] ),
				'is_mine'       => $user_id > 0 && $user_id === $creator,
				'pinned'        => ! empty( $row['pinned_at'] ),
				'pinned_at'     => empty( $row['pinned_at'] ) ? null : (string) $row['pinned_at'],
				'sound'         => null === $sound
					? null
					: $this->sound_row( $sound, $origin_map, $settings, $client ),
				'stitch_source' => null === ( $stitch_map[ (int) ( $row['stitch_of'] ?? 0 ) ] ?? null )
					? null
					: array(
						'id'      => (int) $stitch_map[ (int) $row['stitch_of'] ]['id'],
						'slug'    => (string) $stitch_map[ (int) $row['stitch_of'] ]['slug'],
						'creator' => $this->creator_payload( (int) $stitch_map[ (int) $row['stitch_of'] ]['user_id'] ),
					),
			);
		}

		return $out;
	}

	/**
	 * Comments as the app wants them.
	 *
	 * @param array<int, array<string, mixed>|null> $rows    Comment rows.
	 * @param ShortsRepository                      $repo    Repository.
	 * @param int                                   $user_id Viewer.
	 * @return array<int, array<string, mixed>>
	 */
	private function comment_payloads( array $rows, ShortsRepository $repo, int $user_id ): array {
		$rows = array_values( array_filter( $rows, 'is_array' ) );
		if ( array() === $rows ) {
			return array();
		}

		$ids      = array_map( static fn( array $row ): int => (int) $row['id'], $rows );
		$liked    = $repo->liked_comments( $ids, $user_id );
		$disliked = $repo->disliked_comments( $ids, $user_id );

		// One owner lookup per video, not per comment: the "creator" tag on a
		// reply is what makes the creator's answers easy to find.
		$owners = array();

		$out = array();
		foreach ( $rows as $row ) {
			$id     = (int) $row['id'];
			$author = (int) $row['user_id'];
			$short  = (int) $row['short_id'];

			if ( ! array_key_exists( $short, $owners ) ) {
				$owners[ $short ] = $repo->short_owner( $short );
			}

			$out[] = array(
				'id'          => $id,
				'short_id'    => $short,
				'parent_id'   => (int) $row['parent_id'],
				'body'        => (string) $row['body'],
				'like_count'  => (int) $row['like_count'],
				'reply_count' => (int) $row['reply_count'],
				'liked'       => isset( $liked[ $id ] ),
				// Private: the app greys the arrow, it never prints a number.
				'disliked'    => isset( $disliked[ $id ] ),
				'pinned'      => ! empty( $row['pinned'] ),
				'creator_liked' => ! empty( $row['creator_liked'] ),
				'is_mine'     => $user_id > 0 && $user_id === $author,
				'is_creator'  => $owners[ $short ] > 0 && $author === $owners[ $short ],
				'created_at'  => (string) $row['created_at'],
				'author'      => $this->creator_payload( $author ),
			);
		}

		return $out;
	}

	/**
	 * A sound, with where it is played from.
	 *
	 * @param array<string, mixed> $sound Sound row.
	 * @param ShortsRepository     $repo  Repository.
	 * @return array<string, mixed>
	 */
	private function sound_payload( array $sound, ShortsRepository $repo ): array {
		$origin = (int) $sound['origin_short_id'];
		$short  = $origin > 0 ? $repo->find( $origin, get_current_user_id() ) : null;

		$settings = StorageSettings::load();
		$client   = $settings->is_configured() ? new B2Client( $settings ) : null;

		// One sound at a time is where a dark picture is worth replacing:
		// the page header and the search row. The choice is stored, so the
		// feed's many sounds per page reuse it without measuring anything.
		$sound['cover_key'] = $this->sound_cover_key( $sound, $short, $repo, $client );

		$payload = $this->sound_row(
			$sound,
			null === $short ? array() : array( $origin => $short ),
			$settings,
			$client
		);

		$payload['can_rename'] = $this->may_rename( $sound );

		return $payload;
	}

	/**
	 * The cover a sound is shown with, avoiding black ones.
	 *
	 * The origin video's cover first, as before; when that one is (nearly)
	 * black, the most-liked other videos using the sound are tried in turn.
	 * Each cover's brightness is remembered for a month, so a page that is
	 * opened again measures nothing.
	 *
	 * @param array<string, mixed>      $sound  Sound row.
	 * @param array<string, mixed>|null $origin Origin video row.
	 * @param ShortsRepository          $repo   Repository.
	 * @param B2Client|null             $client Storage client.
	 */
	private function sound_cover_key( array $sound, ?array $origin, ShortsRepository $repo, ?B2Client $client ): string {
		$stored = (string) ( $sound['cover_key'] ?? '' );
		if ( '' !== $stored ) {
			return $stored;
		}

		$origin_key = null === $origin ? '' : (string) $origin['thumb_key'];

		if ( null === $client || ! ImageBrightness::available() ) {
			return $origin_key;
		}

		$candidates = '' === $origin_key ? array() : array( $origin_key );
		foreach ( $repo->by_sound( (int) $sound['id'], self::COVER_CANDIDATES, 0 ) as $row ) {
			$key = (string) ( $row['thumb_key'] ?? '' );
			if ( '' !== $key && ! in_array( $key, $candidates, true ) ) {
				$candidates[] = $key;
			}
		}

		foreach ( array_slice( $candidates, 0, self::COVER_CANDIDATES ) as $key ) {
			$cache = 'animeh_cover_dark_' . md5( $key );
			$dark  = get_transient( $cache );

			if ( false === $dark ) {
				$bytes = $client->get_object( $key );
				if ( is_wp_error( $bytes ) ) {
					continue;
				}

				$dark = ImageBrightness::is_dark( $bytes ) ? 'y' : 'n';
				set_transient( $cache, $dark, 30 * DAY_IN_SECONDS );
			}

			if ( 'n' === $dark ) {
				$repo->set_sound_cover( (int) $sound['id'], $key );
				return $key;
			}
		}

		// Every one of them is dark: the origin's, as before, and the next
		// visit tries again in case a brighter video has used the sound since.
		return $origin_key;
	}

	/**
	 * How many covers are considered for a sound's picture.
	 */
	private const COVER_CANDIDATES = 6;

	/**
	 * A sound, from rows a caller already has.
	 *
	 * The same shape as {@see self::sound_payload()}, without going back to the
	 * database or building a second storage client. The feed calls this one: it
	 * has already fetched every sound on the page and every video those sounds
	 * are played from, and doing it again per row is how a page of ten became
	 * fifty queries.
	 *
	 * @param array<string, mixed>                $sound    Sound row.
	 * @param array<int, array<string, mixed>>    $origins  Videos, by id.
	 * @param StorageSettings                     $settings Storage settings.
	 * @param B2Client|null                       $client   Client, when configured.
	 * @return array<string, mixed>
	 */
	private function sound_row( array $sound, array $origins, StorageSettings $settings, ?B2Client $client ): array {
		$origin = (int) $sound['origin_short_id'];
		$short  = $origins[ $origin ] ?? null;

		return array(
			'id'        => (int) $sound['id'],
			'title'     => (string) $sound['title'],
			'author'    => (string) $sound['author'],
			'use_count' => (int) $sound['use_count'],
			// A sound has no file of its own — it is the audio of the video it
			// came from — so the page plays that video's cover and audio.
			'origin_id' => $origin,
			'cover_url' => $this->url_for( $this->stored_sound_cover( $sound, $short ), $settings, $client ),
			'is_mine'   => get_current_user_id() > 0 && (int) ( $sound['created_by'] ?? 0 ) === get_current_user_id(),
		);
	}

	/**
	 * A sound's picture without measuring anything: the one chosen earlier,
	 * else the origin video's cover.
	 *
	 * @param array<string, mixed>      $sound Sound row.
	 * @param array<string, mixed>|null $short Origin video row.
	 */
	private function stored_sound_cover( array $sound, ?array $short ): string {
		$chosen = (string) ( $sound['cover_key'] ?? '' );
		if ( '' !== $chosen ) {
			return $chosen;
		}

		return null === $short ? '' : (string) $short['thumb_key'];
	}

	/**
	 * Who made something.
	 *
	 * @param int $user_id Account.
	 * @return array<string, mixed>
	 */
	private function creator_payload( int $user_id ): array {
		$user = get_userdata( $user_id );

		if ( ! $user instanceof WP_User ) {
			return array(
				'id'           => 0,
				'username'     => '',
				'display_name' => __( 'Silinmiş hesap', 'animeh' ),
				'avatar'       => '',
				'bio'          => '',
				'link'         => '',
			);
		}

		return array(
			'id'           => $user_id,
			'username'     => $user->user_login,
			'display_name' => $user->display_name,
			'avatar'       => AuthController::avatar_url( $user_id ),
			'bio'          => (string) get_user_meta( $user_id, self::BIO_META, true ),
			'link'         => (string) get_user_meta( $user_id, self::LINK_META, true ),
		);
	}

	/* ── Internals ───────────────────────────────────────────────────── */

	/**
	 * Like/unlike/save/unsave, which differ only in which method they call.
	 *
	 * @param WP_REST_Request $request Request.
	 * @param string          $action  Repository method.
	 * @return WP_REST_Response|WP_Error
	 */
	private function react( WP_REST_Request $request, string $action ) {
		$repo  = new ShortsRepository();
		$short = $repo->find( (int) $request->get_param( 'id' ), get_current_user_id() );

		if ( null === $short ) {
			return $this->not_found();
		}

		$user_id = get_current_user_id();
		$changed = $repo->{$action}( (int) $short['id'], $user_id );

		if ( $changed && 'like' === $action && (int) $short['user_id'] !== $user_id ) {
			$this->notify(
				array( (int) $short['user_id'] ),
				__( 'Yeni beğeni', 'animeh' ),
				sprintf(
					/* translators: %s: display name */
					__( '%s videonu beğendi.', 'animeh' ),
					$this->creator_name( $user_id )
				),
				array(
					'type'     => 'short_like',
					'short_id' => (string) $short['id'],
				)
			);
		}

		$fresh = $repo->find( (int) $short['id'], get_current_user_id() );
		$items = $this->payloads( array( $fresh ?? $short ), $repo, $user_id );

		return new WP_REST_Response( $items[0] );
	}

	/**
	 * Like or unlike a comment.
	 *
	 * @param WP_REST_Request $request Request.
	 * @param bool            $on      Whether to like.
	 * @return WP_REST_Response|WP_Error
	 */
	private function react_comment( WP_REST_Request $request, bool $on ) {
		$repo    = new ShortsRepository();
		$comment = $repo->comment( (int) $request->get_param( 'id' ) );

		if ( null === $comment ) {
			return $this->not_found();
		}

		$user_id = get_current_user_id();

		if ( $on ) {
			$repo->like_comment( (int) $comment['id'], $user_id );
		} else {
			$repo->unlike_comment( (int) $comment['id'], $user_id );
		}

		// The creator liking a comment is a badge, not a like: the app shows
		// it beside the answer the creator thought worth keeping.
		$owner = $repo->short_owner( (int) $comment['short_id'] );
		if ( $owner > 0 && $owner === $user_id ) {
			$repo->mark_creator_like( (int) $comment['id'], $on );
		}

		$fresh = $repo->comment( (int) $comment['id'] );
		$items = $this->comment_payloads( array( $fresh ?? $comment ), $repo, $user_id );

		return new WP_REST_Response( $items[0] );
	}

	/**
	 * Pin a comment on its video. The video's creator only, one per video.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function pin_comment( WP_REST_Request $request ) {
		return $this->set_comment_pin( $request, true );
	}

	/**
	 * Take the pin off a comment.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function unpin_comment( WP_REST_Request $request ) {
		return $this->set_comment_pin( $request, false );
	}

	/**
	 * Shared body of pin/unpin.
	 *
	 * @param WP_REST_Request $request Request.
	 * @param bool            $on      Pin or unpin.
	 * @return WP_REST_Response|WP_Error
	 */
	private function set_comment_pin( WP_REST_Request $request, bool $on ) {
		$repo    = new ShortsRepository();
		$comment = $repo->comment( (int) $request->get_param( 'id' ) );

		if ( null === $comment ) {
			return $this->not_found();
		}

		$user_id = get_current_user_id();
		$owner   = $repo->short_owner( (int) $comment['short_id'] );

		// The video's creator owns the pinned slot; a comment's author does
		// not get to put their own reply on top.
		if ( $owner <= 0 || $owner !== $user_id ) {
			return $this->forbidden();
		}

		if ( $on ) {
			$repo->pin_comment( (int) $comment['id'], (int) $comment['short_id'] );
		} else {
			$repo->unpin_comment( (int) $comment['id'] );
		}

		$fresh = $repo->comment( (int) $comment['id'] );
		$items = $this->comment_payloads( array( $fresh ?? $comment ), $repo, $user_id );

		return new WP_REST_Response( $items[0] );
	}

	/**
	 * Dislike a comment.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function dislike_comment( WP_REST_Request $request ) {
		return $this->react_dislike( $request, true );
	}

	/**
	 * Undo a dislike.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function undislike_comment( WP_REST_Request $request ) {
		return $this->react_dislike( $request, false );
	}

	/**
	 * Shared body of dislike/undislike.
	 *
	 * @param WP_REST_Request $request Request.
	 * @param bool            $on      Dislike or undo.
	 * @return WP_REST_Response|WP_Error
	 */
	private function react_dislike( WP_REST_Request $request, bool $on ) {
		$repo    = new ShortsRepository();
		$comment = $repo->comment( (int) $request->get_param( 'id' ) );

		if ( null === $comment ) {
			return $this->not_found();
		}

		$user_id = get_current_user_id();
		$repo->dislike_comment( (int) $comment['id'], $user_id, $on );

		$fresh = $repo->comment( (int) $comment['id'] );
		$items = $this->comment_payloads( array( $fresh ?? $comment ), $repo, $user_id );

		return new WP_REST_Response( $items[0] );
	}

	/**
	 * Creators to suggest when the friends feed is empty.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response
	 */
	public function suggest( WP_REST_Request $request ): WP_REST_Response {
		$repo  = new ShortsRepository();
		$q     = (string) $request->get_param( 'q' );
		$items = array();

		foreach ( $repo->suggest_creators( get_current_user_id(), $q ) as $user_id ) {
			$items[] = $this->creator_payload( $user_id );
		}

		return new WP_REST_Response( array( 'items' => $items ) );
	}

	/**
	 * Store and announce the `@mentions` in a body.
	 *
	 * @param ShortsRepository $repo       Repository.
	 * @param int              $short_id   Video.
	 * @param int              $comment_id Comment, or 0 for a caption.
	 * @param int              $user_id    Author.
	 * @param string           $text       Body as typed.
	 */
	private function notify_mentions( ShortsRepository $repo, int $short_id, int $comment_id, int $user_id, string $text ): void {
		$targets = $repo->sync_mentions( $short_id, $comment_id, $user_id, $text );

		if ( array() === $targets ) {
			return;
		}

		$this->notify(
			$targets,
			__( 'Bir gönderide senden bahsetti', 'animeh' ),
			sprintf(
				/* translators: %s: display name */
				__( '%s seni bir gönderide andı.', 'animeh' ),
				$this->creator_name( $user_id )
			),
			array(
				'type'       => 'mention',
				'short_id'   => (string) $short_id,
				'comment_id' => (string) $comment_id,
			)
		);
	}

	/**
	 * Delete a video's row and the objects behind it.
	 *
	 * @param array<string, mixed> $short Short row.
	 * @param ShortsRepository     $repo  Repository.
	 */
	private function remove( array $short, ShortsRepository $repo ): void {
		$settings = StorageSettings::load();

		if ( $settings->is_configured() ) {
			$client = new B2Client( $settings );

			foreach ( array( (string) $short['storage_key'], (string) $short['thumb_key'] ) as $key ) {
				if ( '' !== $key ) {
					$client->delete_object( $key );
				}
			}
		}

		$repo->delete( (int) $short['id'] );
	}

	/**
	 * Whether the signed-in account may change this video.
	 *
	 * @param array<string, mixed> $short Short row.
	 */
	private function may_edit( array $short ): bool {
		return (int) $short['user_id'] === get_current_user_id() || Permissions::current_user_can_manage();
	}

	/**
	 * An address for a stored object.
	 *
	 * @param string          $key      Object key.
	 * @param StorageSettings $settings Storage settings.
	 * @param B2Client|null   $client   Client, when storage is configured.
	 */
	private function url_for( string $key, StorageSettings $settings, ?B2Client $client ): string {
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
	 * Turn a requested publish time into the UTC MySQL form, or an error.
	 *
	 * @param string $value ISO 8601 or a MySQL datetime, as sent by the app.
	 * @return string|WP_Error
	 */
	private function parse_publish_at( string $value ) {
		$timestamp = strtotime( $value );

		if ( false === $timestamp ) {
			return new WP_Error(
				'BAD_SCHEDULE',
				__( 'Zamanlama okunamadı.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		$normalized = Schedule::normalize( $value, time() );

		if ( null === $normalized ) {
			return new WP_Error(
				'BAD_SCHEDULE',
				__( 'Zamanlama 10 dakika ile 30 gün arasında olmalı.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		return $normalized;
	}

	/**
	 * What to call a creator.
	 *
	 * @param int $user_id Account.
	 */
	private function creator_name( int $user_id ): string {
		$user = get_userdata( $user_id );

		if ( ! $user instanceof WP_User ) {
			return 'animeh';
		}

		return '' !== $user->display_name ? $user->display_name : $user->user_login;
	}

	/**
	 * Accounts whose name matches a phrase.
	 *
	 * @param string $query What was typed.
	 * @return array<int, int>
	 */
	private function search_users( string $query ): array {
		$query = trim( $query );
		if ( '' === $query ) {
			return array();
		}

		$found = get_users(
			array(
				'search'         => '*' . $query . '*',
				'search_columns' => array( 'user_login', 'user_nicename', 'display_name' ),
				'number'         => 10,
				'fields'         => 'ID',
			)
		);

		return array_map( 'intval', (array) $found );
	}

	/**
	 * Upload parts, in the shape the client expects.
	 *
	 * @param array<int, mixed> $parts What was sent.
	 * @return array<int, array{part_number: int, etag: string}>
	 */
	private function normalise_parts( array $parts ): array {
		$out = array();

		foreach ( $parts as $part ) {
			if ( ! is_array( $part ) ) {
				continue;
			}

			$number = (int) ( $part['part_number'] ?? $part['partNumber'] ?? 0 );
			$etag   = trim( (string) ( $part['etag'] ?? $part['eTag'] ?? '' ) );

			if ( $number <= 0 || '' === $etag ) {
				continue;
			}

			$out[] = array(
				'part_number' => $number,
				'etag'        => $etag,
			);
		}

		return $out;
	}

	/**
	 * Cut a string to a length in characters.
	 *
	 * @param string $value What was sent.
	 * @param int    $limit Characters.
	 */
	private function clamp( string $value, int $limit ): string {
		return mb_substr( $value, 0, $limit, 'UTF-8' );
	}

	/**
	 * Send a push, if the site has push configured.
	 *
	 * @param array<int, int>      $user_ids Recipients.
	 * @param string               $title    Notification title.
	 * @param string               $body     Notification body.
	 * @param array<string, string> $data    Payload.
	 */
	private function notify( array $user_ids, string $title, string $body, array $data ): int {
		return ( new Notifier() )->to_users( $user_ids, $title, $body, $data );
	}

	/**
	 * The `id` path argument, which most of these routes share.
	 *
	 * @return array<string, array<string, mixed>>
	 */
	private function id_arg(): array {
		return array(
			'id' => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
		);
	}

	/**
	 * 404.
	 */
	private function not_found(): WP_Error {
		return new WP_Error( 'animeh_short_not_found', __( 'Video bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
	}

	/**
	 * 403.
	 */
	private function forbidden(): WP_Error {
		return new WP_Error( 'animeh_short_forbidden', __( 'Bu video senin değil.', 'animeh' ), array( 'status' => 403 ) );
	}
}
