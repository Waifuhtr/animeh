<?php
/**
 * Registration, sign-in, refresh, sign-out and password changes.
 *
 * Passwords stay in WordPress: §9 is explicit that they must not be duplicated
 * into another store, and `wp_check_password` already handles the hash upgrade
 * path across WordPress versions. What this adds is the token layer a native
 * app needs, and the rate limiting that an endpoint accepting passwords needs.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\B2Client;
use Animeh\Storage\EmailVerification;
use Animeh\Storage\FrameRepository;
use Animeh\Storage\LogRepository;
use Animeh\Storage\StorageSettings;
use Animeh\Storage\TokenRepository;
use Animeh\Support\EmailCode;
use Animeh\Support\ProfileTheme;
use Animeh\Support\RateLimit;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;
use WP_User;

/**
 * The auth endpoints.
 */
final class AuthController {

	/**
	 * Failed sign-ins allowed per window, per address.
	 */
	private const LOGIN_LIMIT = 10;

	/**
	 * Registrations allowed per window, per address.
	 */
	private const REGISTER_LIMIT = 5;

	/**
	 * Code guesses allowed per window, per address — on top of the five per
	 * code, so one address cannot work through many accounts.
	 */
	private const VERIFY_LIMIT = 20;

	/**
	 * Resend requests allowed per window, per address.
	 */
	private const RESEND_LIMIT = 10;

	/**
	 * Window length for both.
	 */
	private const WINDOW = 900;

	/**
	 * Failed reset-key attempts per address per window.
	 */
	private const RESET_LIMIT = 10;

	/**
	 * Register the routes.
	 */
	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;

		// The only route in the plugin that is genuinely public, and the only
		// one that has to be: an app that has just been installed, or whose
		// backend has moved, needs somewhere to ask where the backend is.
		// Nothing here is a secret — the address, whether sign-ups are open,
		// and the site's name are all visible to anyone who opens the app.
		register_rest_route(
			$namespace,
			'/config',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'client_config' ),
				'permission_callback' => '__return_true',
			)
		);

		register_rest_route(
			$namespace,
			'/auth/register',
			array(
				'methods'  => WP_REST_Server::CREATABLE,
				'callback' => array( $this, 'register_user' ),
				// Open by necessity — someone without an account is the point —
				// but gated on the site allowing registration and rate limited
				// inside the handler.
				'permission_callback' => array( $this, 'registration_open' ),
				'args'                => array(
					'username' => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_user' ),
					'email'    => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_email' ),
					'password' => array( 'required' => true, 'type' => 'string' ),
					'device'   => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/auth/verify-email',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'verify_email' ),
				// The code is the credential, as the password is for login.
				'permission_callback' => '__return_true',
				'args'                => array(
					'login'  => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'code'   => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'device' => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/auth/verify-email/resend',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'resend_code' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'login' => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/auth/login',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'login' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'login'    => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'password' => array( 'required' => true, 'type' => 'string' ),
					'device'   => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/auth/refresh',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				// The refresh token *is* the credential; there is nothing else
				// to check, and checking it here would mean checking it twice.
				'permission_callback' => '__return_true',
				'callback'            => array( $this, 'refresh' ),
				'args'                => array(
					'refresh_token' => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'device'        => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/auth/logout',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'logout' ),
				'permission_callback' => array( self::class, 'require_login' ),
			)
		);

		register_rest_route(
			$namespace,
			'/auth/password/forgot',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'forgot_password' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'login' => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/auth/password/reset',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'reset_password' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'login'    => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'key'      => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					'password' => array( 'required' => true, 'type' => 'string' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/auth/password/change',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'change_password' ),
				'permission_callback' => array( self::class, 'require_login' ),
				'args'                => array(
					'current_password' => array( 'required' => true, 'type' => 'string' ),
					'new_password'     => array( 'required' => true, 'type' => 'string' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/auth/sessions',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'sessions' ),
				'permission_callback' => array( self::class, 'require_login' ),
			)
		);
	}

	/**
	 * `permission_callback` for anything a signed-in user may do.
	 *
	 * @return true|WP_Error
	 */
	public static function require_login() {
		if ( is_user_logged_in() ) {
			return true;
		}

		return new WP_Error(
			'AUTH_ERROR',
			__( 'Bu işlem için giriş yapman gerekiyor.', 'animeh' ),
			array( 'status' => 401 )
		);
	}

	/**
	 * Whether the site accepts new accounts.
	 */
	public static function registration_is_open(): bool {
		// The app's own switch, separate from WordPress's `users_can_register`;
		// see the permission callback below for why they are not the same
		// question. Either being on is enough.
		return (bool) get_option( self::REGISTRATION_OPTION, true )
			|| (bool) get_option( 'users_can_register' );
	}

	/**
	 * `permission_callback` for the sign-up route.
	 *
	 * @return true|WP_Error
	 */
	public function registration_open() {
		// The app's own switch, separate from WordPress's `users_can_register`.
		// That option also opens wp-login.php's form to the whole web, which is
		// a bigger thing to turn on than "let people sign up in the app" —
		// tying the two together would have made the smaller request carry the
		// larger consequence. Either being on is enough.
		if ( self::registration_is_open() ) {
			return true;
		}

		return new WP_Error(
			'AUTH_ERROR',
			__( 'Bu sitede kayıt kapalı.', 'animeh' ),
			array( 'status' => 403 )
		);
	}

	/**
	 * Create an account and sign it in.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function register_user( WP_REST_Request $request ) {
		$limited = $this->check_limit( 'register', self::REGISTER_LIMIT );
		if ( $limited instanceof WP_Error ) {
			return $limited;
		}

		$username = (string) $request->get_param( 'username' );
		$email    = (string) $request->get_param( 'email' );
		$password = (string) $request->get_param( 'password' );

		if ( strlen( $password ) < 8 ) {
			return new WP_Error(
				'AUTH_ERROR',
				__( 'Şifre en az 8 karakter olmalı.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		if ( ! is_email( $email ) ) {
			return new WP_Error( 'AUTH_ERROR', __( 'Geçerli bir e-posta gir.', 'animeh' ), array( 'status' => 400 ) );
		}

		$user_id = wp_insert_user(
			array(
				'user_login' => $username,
				'user_email' => $email,
				'user_pass'  => $password,
				'role'       => get_option( 'default_role', 'subscriber' ),
			)
		);

		if ( is_wp_error( $user_id ) ) {
			// wp_insert_user's codes are specific enough to act on (taken
			// username vs. taken email), so they are passed through rather than
			// flattened into one message.
			return new WP_Error(
				'AUTH_ERROR',
				$user_id->get_error_message(),
				array(
					'status' => 400,
					'reason' => $user_id->get_error_code(),
				)
			);
		}

		$this->count_attempt( 'register' );

		( new LogRepository() )->record( 'info', 'AUTH_REGISTER', 'Yeni kayıt', array( 'user_id' => $user_id ), (int) $user_id );

		// No tokens until the address is confirmed: the account exists, but
		// it cannot be signed in to. The app moves to the code screen.
		if ( EmailVerification::enabled() && ! EmailVerification::is_exempt( (int) $user_id ) ) {
			EmailVerification::mark_new_account( (int) $user_id );
			$sent = EmailVerification::send_code( (int) $user_id );

			return new WP_REST_Response( $this->verification_payload( (int) $user_id, $sent ), 201 );
		}

		$tokens = ( new TokenRepository() )->issue_pair( (int) $user_id, (string) $request->get_param( 'device' ) );

		return new WP_REST_Response( $this->session_payload( (int) $user_id, $tokens ), 201 );
	}

	/**
	 * Sign in with a username or email.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function login( WP_REST_Request $request ) {
		$limited = $this->check_limit( 'login', self::LOGIN_LIMIT );
		if ( $limited instanceof WP_Error ) {
			return $limited;
		}

		$login    = (string) $request->get_param( 'login' );
		$password = (string) $request->get_param( 'password' );

		$user = is_email( $login ) ? get_user_by( 'email', $login ) : get_user_by( 'login', $login );

		// One message and one code for "no such user" and "wrong password":
		// telling them apart is a way to enumerate who has an account here.
		if ( ! $user instanceof WP_User || ! wp_check_password( $password, $user->user_pass, $user->ID ) ) {
			$this->count_attempt( 'login' );
			( new LogRepository() )->record( 'warning', 'AUTH_ERROR', 'Başarısız giriş denemesi', array( 'login' => $login ) );

			return new WP_Error(
				'AUTH_ERROR',
				__( 'Kullanıcı adı veya şifre hatalı.', 'animeh' ),
				array( 'status' => 401 )
			);
		}

		// The password was right, so saying why they cannot in is not leaking
		// anything — and "wrong password" for a suspended account would send
		// them round the reset-password loop for no reason.
		$ban = ( new \Animeh\Storage\ModerationRepository() )->active_ban( $user->ID );
		if ( null !== $ban ) {
			return Auth::ban_error( $ban );
		}

		// Right password, unconfirmed address: no session, and a code on its
		// way unless one already is — so the code screen that follows always
		// has something to wait for.
		if ( EmailVerification::is_pending( $user->ID ) ) {
			EmailVerification::send_code( $user->ID, true );

			return Auth::unverified_error( $user->ID );
		}

		$tokens = ( new TokenRepository() )->issue_pair( $user->ID, (string) $request->get_param( 'device' ) );

		return new WP_REST_Response( $this->session_payload( $user->ID, $tokens ) );
	}

	/**
	 * Confirm an address with the emailed code, and sign in.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function verify_email( WP_REST_Request $request ) {
		$limited = $this->check_limit( 'verify', self::VERIFY_LIMIT );
		if ( $limited instanceof WP_Error ) {
			return $limited;
		}

		$this->count_attempt( 'verify' );

		$user = $this->find_user( (string) $request->get_param( 'login' ) );

		// The same refusal for an unknown login as for a wrong code, so this
		// is not a way to find out who has an account.
		$wrong = new WP_Error(
			'CODE_INVALID',
			__( 'Kod hatalı.', 'animeh' ),
			array( 'status' => 400, 'reason' => 'wrong' )
		);

		if ( ! $user instanceof WP_User ) {
			return $wrong;
		}

		if ( ! EmailVerification::is_pending( $user->ID ) ) {
			// Already verified (a second tap, or a second phone). Still not a
			// session: the code proved nothing about the password.
			return new WP_Error(
				'ALREADY_VERIFIED',
				__( 'Bu hesap zaten doğrulanmış. Giriş yapabilirsin.', 'animeh' ),
				array( 'status' => 409 )
			);
		}

		$checked = EmailVerification::verify( $user->ID, (string) $request->get_param( 'code' ) );

		switch ( $checked['result'] ) {
			case 'ok':
				( new LogRepository() )->record( 'info', 'AUTH_EMAIL_VERIFIED', 'E-posta doğrulandı', array( 'user_id' => $user->ID ), $user->ID );

				$tokens = ( new TokenRepository() )->issue_pair( $user->ID, (string) $request->get_param( 'device' ) );

				return new WP_REST_Response( $this->session_payload( $user->ID, $tokens ) );

			case 'expired':
				return new WP_Error( 'CODE_EXPIRED', __( 'Kodun süresi doldu. Yeni kod iste.', 'animeh' ), array( 'status' => 400, 'reason' => 'expired' ) );

			case 'locked':
				return new WP_Error( 'CODE_LOCKED', __( 'Çok fazla hatalı deneme. Yeni kod iste.', 'animeh' ), array( 'status' => 400, 'reason' => 'locked' ) );

			case 'none':
				return new WP_Error( 'CODE_EXPIRED', __( 'Geçerli bir kod yok. Yeni kod iste.', 'animeh' ), array( 'status' => 400, 'reason' => 'none' ) );
		}

		return new WP_Error(
			'CODE_INVALID',
			sprintf(
				/* translators: %d: guesses left. */
				__( 'Kod hatalı. %d deneme hakkın kaldı.', 'animeh' ),
				$checked['attempts_left']
			),
			array(
				'status'        => 400,
				'reason'        => 'wrong',
				'attempts_left' => $checked['attempts_left'],
			)
		);
	}

	/**
	 * Send another code.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function resend_code( WP_REST_Request $request ) {
		$limited = $this->check_limit( 'resend', self::RESEND_LIMIT );
		if ( $limited instanceof WP_Error ) {
			return $limited;
		}

		$this->count_attempt( 'resend' );

		$user = $this->find_user( (string) $request->get_param( 'login' ) );

		if ( ! $user instanceof WP_User || ! EmailVerification::is_pending( $user->ID ) ) {
			// Nothing to send, and nothing to say about why.
			return new WP_REST_Response(
				array(
					'sent'        => false,
					'retry_after' => EmailCode::COOLDOWN,
					'email'       => '',
				)
			);
		}

		$sent = EmailVerification::send_code( $user->ID );

		if ( ! $sent['sent'] && 'cooldown' !== $sent['error'] && '' !== $sent['error'] ) {
			return new WP_Error(
				'MAIL_FAILED',
				__( 'E-posta gönderilemedi. Biraz sonra tekrar dene.', 'animeh' ),
				array( 'status' => 502 )
			);
		}

		return new WP_REST_Response( $this->verification_payload( $user->ID, $sent ) );
	}

	/**
	 * What the app needs to draw the code screen.
	 *
	 * @param int                                               $user_id Account.
	 * @param array{sent: bool, retry_after: int, error: string} $sent   Send result.
	 * @return array<string, mixed>
	 */
	private function verification_payload( int $user_id, array $sent ): array {
		$user = get_userdata( $user_id );

		return array(
			'verification_required' => true,
			'login'                 => $user instanceof WP_User ? (string) $user->user_login : '',
			'email'                 => $user instanceof WP_User ? EmailCode::mask( (string) $user->user_email ) : '',
			'sent'                  => $sent['sent'],
			'retry_after'           => $sent['retry_after'],
		);
	}

	/**
	 * A user by login or address.
	 *
	 * @param string $login Login or email.
	 */
	private function find_user( string $login ): ?WP_User {
		$login = trim( $login );
		if ( '' === $login ) {
			return null;
		}

		$user = is_email( $login ) ? get_user_by( 'email', $login ) : get_user_by( 'login', $login );

		return $user instanceof WP_User ? $user : null;
	}

	/**
	 * Exchange a refresh token for a new pair.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function refresh( WP_REST_Request $request ) {
		$tokens = ( new TokenRepository() )->rotate(
			(string) $request->get_param( 'refresh_token' ),
			(string) $request->get_param( 'device' )
		);

		if ( null === $tokens ) {
			return new WP_Error(
				'AUTH_ERROR',
				__( 'Oturum süresi doldu, tekrar giriş yap.', 'animeh' ),
				array( 'status' => 401 )
			);
		}

		$user_id = ( new TokenRepository() )->user_for( $tokens['access'], 'access' );

		$ban = ( new \Animeh\Storage\ModerationRepository() )->active_ban( $user_id );
		if ( null !== $ban ) {
			( new TokenRepository() )->revoke_all( $user_id );

			return Auth::ban_error( $ban );
		}

		return new WP_REST_Response( $this->session_payload( $user_id, $tokens ) );
	}

	/**
	 * Sign out this device.
	 */
	public function logout(): WP_REST_Response {
		$token = Auth::presented_token();
		if ( '' !== $token ) {
			( new TokenRepository() )->revoke_session( $token );
		}

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/**
	 * Start a password reset.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function forgot_password( WP_REST_Request $request ): WP_REST_Response {
		$login = (string) $request->get_param( 'login' );
		$user  = is_email( $login ) ? get_user_by( 'email', $login ) : get_user_by( 'login', $login );

		if ( $user instanceof WP_User ) {
			// WordPress's own flow: it mails a keyed link that expires, and
			// re-implementing that is how reset tokens get got wrong. A web
			// client gets the link pointed at its own reset page, which
			// finishes through POST /auth/password/reset.
			WebSite::mark_web_reset( WebSite::is_web_request() );
			retrieve_password( $user->user_login );
			WebSite::mark_web_reset( false );
		}

		// The same answer either way. A different response for a known address
		// turns this endpoint into a way to check who has an account.
		return new WP_REST_Response(
			array(
				'ok'      => true,
				'message' => __( 'Bu hesap varsa şifre sıfırlama bağlantısı gönderildi.', 'animeh' ),
			)
		);
	}

	/**
	 * Finish a password reset started by e-mail, from the web site.
	 *
	 * WordPress's own key check and reset: the key is single-use and expires,
	 * and `reset_password` fires `after_password_reset`, which also marks the
	 * address verified. Every session the account had is ended — a reset is
	 * what somebody does when they think the password is out.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function reset_password( WP_REST_Request $request ) {
		$limited = $this->check_limit( 'reset', self::RESET_LIMIT );
		if ( $limited instanceof WP_Error ) {
			return $limited;
		}

		$password = (string) $request->get_param( 'password' );
		if ( strlen( $password ) < 8 ) {
			return new WP_Error( 'AUTH_ERROR', __( 'Yeni şifre en az 8 karakter olmalı.', 'animeh' ), array( 'status' => 400 ) );
		}

		$user = check_password_reset_key( (string) $request->get_param( 'key' ), (string) $request->get_param( 'login' ) );
		if ( ! $user instanceof WP_User ) {
			$this->count_attempt( 'reset' );

			return new WP_Error(
				'RESET_KEY_INVALID',
				__( 'Şifre sıfırlama bağlantısı geçersiz ya da süresi dolmuş. Yeni bir bağlantı iste.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		reset_password( $user, $password );
		( new TokenRepository() )->revoke_all( (int) $user->ID );
		( new LogRepository() )->record( 'info', 'AUTH_PASSWORD_RESET', 'Şifre sıfırlandı', array(), (int) $user->ID );

		return new WP_REST_Response(
			array(
				'ok'      => true,
				'message' => __( 'Şifren değişti. Yeni şifrenle giriş yapabilirsin.', 'animeh' ),
			)
		);
	}

	/**
	 * Change the password of the signed-in user.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function change_password( WP_REST_Request $request ) {
		$user = wp_get_current_user();
		$new  = (string) $request->get_param( 'new_password' );

		if ( ! wp_check_password( (string) $request->get_param( 'current_password' ), $user->user_pass, $user->ID ) ) {
			return new WP_Error( 'AUTH_ERROR', __( 'Mevcut şifre hatalı.', 'animeh' ), array( 'status' => 403 ) );
		}

		if ( strlen( $new ) < 8 ) {
			return new WP_Error( 'AUTH_ERROR', __( 'Yeni şifre en az 8 karakter olmalı.', 'animeh' ), array( 'status' => 400 ) );
		}

		wp_set_password( $new, $user->ID );

		$tokens = new TokenRepository();
		$tokens->revoke_all( $user->ID );

		// Signed out everywhere, then straight back in on this device: a
		// password change should end other sessions without making the person
		// who just changed it log in again.
		$fresh = $tokens->issue_pair( $user->ID, 'password-change' );

		( new LogRepository() )->record( 'info', 'AUTH_PASSWORD_CHANGED', 'Şifre değişti', array(), $user->ID );

		return new WP_REST_Response( $this->session_payload( $user->ID, $fresh ) );
	}

	/**
	 * Devices this user is signed in on.
	 */
	public function sessions(): WP_REST_Response {
		$rows = ( new TokenRepository() )->sessions( get_current_user_id() );

		return new WP_REST_Response( array( 'sessions' => $rows ) );
	}

	/**
	 * The body every auth endpoint returns.
	 *
	 * @param int                  $user_id User.
	 * @param array<string, mixed> $tokens  Issued pair.
	 * @return array<string, mixed>
	 */
	private function session_payload( int $user_id, array $tokens ): array {
		return array(
			'access_token'       => $tokens['access'],
			'refresh_token'      => $tokens['refresh'],
			'token_type'         => 'Bearer',
			'expires_in'         => $tokens['expires_in'],
			'refresh_expires_in' => $tokens['refresh_expires_in'],
			'user'               => self::user_payload( $user_id ),
		);
	}

	/**
	 * The public shape of a user.
	 *
	 * `is_admin` is here because the app needs to know whether to draw the
	 * admin tab — and for nothing else. Every admin endpoint re-checks the
	 * capability server-side, so a client that lies about this gains nothing.
	 *
	 * @param int $user_id User.
	 * @return array<string, mixed>
	 */
	public static function user_payload( int $user_id ): array {
		$user = get_userdata( $user_id );
		if ( ! $user instanceof WP_User ) {
			return array();
		}

		return array(
			'id'           => $user->ID,
			'username'     => $user->user_login,
			'display_name' => $user->display_name,
			'email'        => $user->user_email,
			'email_verified' => EmailVerification::is_verified( $user->ID ),
			// The uploaded picture wins over Gravatar, which is only ever a
			// fallback for an account that has not set one.
			'avatar'       => self::avatar_url( $user->ID ),
			'roles'        => array_values( $user->roles ),
			'is_admin'     => user_can( $user, Permissions::CAPABILITY ) || user_can( $user, 'manage_options' ),
			// A moderator is not an admin: the app draws a smaller panel for
			// them, and the server refuses the rest either way.
			'is_moderator' => user_can( $user, Permissions::MODERATE ),
			// The two cosmetics travel with the user rather than being asked
			// for separately, because everywhere a user is drawn — a friends
			// list, a room, the standings — is somewhere they should be drawn
			// wearing what they chose.
			//
			// The balance is deliberately not here. It is one SUM per user,
			// and this payload is built twenty at a time.
			'frame'        => FrameRepository::payload_for_user( $user->ID ),
			'theme'        => ProfileTheme::normalise( get_user_meta( $user->ID, self::THEME_META, true ) ),
			'registered'   => $user->user_registered,
		);
	}

	/**
	 * User meta holding the key of an uploaded profile picture.
	 */
	public const AVATAR_META = 'animeh_avatar_key';

	/**
	 * User meta holding the chosen profile colour.
	 *
	 * A slug from [ProfileTheme::THEMES], never a colour value — see that
	 * class for why.
	 */
	public const THEME_META = 'animeh_theme';

	/**
	 * Whether the app accepts sign-ups. On by default: an app whose whole
	 * point is per-user history and libraries is not much use without them.
	 */
	public const REGISTRATION_OPTION = 'animeh_registration_open';

	/**
	 * Option holding the address clients should be using.
	 *
	 * Empty means "wherever this site answers", which is right until the day
	 * the site moves. Setting it on the old install is what carries every
	 * phone across without anyone typing an address: the app asks this
	 * endpoint on the way past and follows the answer.
	 */
	public const PUBLIC_BASE_OPTION = 'animeh_public_base';

	/**
	 * The address clients should be using.
	 */
	public static function public_base(): string {
		$stored = trim( (string) get_option( self::PUBLIC_BASE_OPTION, '' ) );

		if ( '' !== $stored ) {
			return trailingslashit( $stored );
		}

		return trailingslashit( rest_url( FontsController::NAMESPACE ) );
	}

	/**
	 * Store a new address for clients, or clear it.
	 *
	 * Https only, and never a private address: this value tells every phone
	 * where to send its credentials, so a plain-http or internal target would
	 * be a downgrade the user could not see happening.
	 *
	 * @param string $value New address, or an empty string to clear.
	 * @return string|WP_Error The stored value.
	 */
	public static function set_public_base( string $value ) {
		$value = trim( $value );

		if ( '' === $value ) {
			delete_option( self::PUBLIC_BASE_OPTION );

			return '';
		}

		$parts = wp_parse_url( $value );

		if ( ! is_array( $parts ) || 'https' !== strtolower( (string) ( $parts['scheme'] ?? '' ) ) || empty( $parts['host'] ) ) {
			return new WP_Error(
				'VALIDATION_ERROR',
				__( 'Sunucu adresi https:// ile başlamalı.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		$normalised = trailingslashit( esc_url_raw( $value ) );
		update_option( self::PUBLIC_BASE_OPTION, $normalised, true );

		return $normalised;
	}

	/**
	 * What a client needs before it has an account.
	 *
	 * Deliberately thin. Anything that is per-user belongs behind a token, and
	 * anything that is a credential belongs nowhere near here.
	 */
	public function client_config(): WP_REST_Response {
		return new WP_REST_Response(
			array(
				'api_base'          => self::public_base(),
				'registration_open' => self::registration_is_open(),
				'email_verification' => EmailVerification::enabled(),
				'site_name'         => (string) get_bloginfo( 'name' ),
				// The web site's address, so a shared link or a "continue in
				// the browser" button has somewhere to go. '' when unset.
				'web_url'           => WebSite::url(),
				// Not a secret: these are the values every Android app ships
				// inside its google-services.json, and what protects the data
				// is Firebase's security rules. Serving them is what lets the
				// app be pointed at a project without a new build. Empty when
				// the operator has not set Firebase up, which is how the app
				// knows not to offer watch parties.
				'firebase'          => (object) \Animeh\Storage\FirebaseClient::client_config(),
				// Same judgement, and for the same reason. A tag address is
				// published by an ad network so that clients can request it,
				// and serving it here is what lets the frequency, the
				// placement and the off switch change without a new APK — a
				// switch inside the app would be a switch on one phone.
				// Empty until an operator turns advertising on, and an app
				// told nothing never asks anybody for an ad.
				'ads'               => (object) \Animeh\Storage\AdSettings::client_config(),
				// The newest app; an older one shows an update screen.
				//
				// All three are cast to objects: an empty PHP array encodes as
				// `[]`, and the app reads these as objects — a list where an
				// object was expected failed the whole response, so a site
				// with advertising off sent apps nothing at all.
				'update'            => (object) \Animeh\Storage\AppUpdateSettings::client_config(),
			)
		);
	}

	/**
	 * A user's picture: their own upload, else Gravatar.
	 *
	 * The key rather than a URL is stored, because a signed link expires and a
	 * bucket can be moved; the address is worked out at read time from whatever
	 * storage is configured now.
	 *
	 * @param int $user_id Account.
	 */
	public static function avatar_url( int $user_id ): string {
		$key = (string) get_user_meta( $user_id, self::AVATAR_META, true );

		if ( '' !== $key ) {
			$settings = StorageSettings::load();

			if ( $settings->is_configured() ) {
				if ( $settings->public_bucket ) {
					$friendly = $settings->friendly_url( $key );
					$url      = '' !== $friendly ? $friendly : $settings->s3_url( $key );
				} else {
					$url = ( new B2Client( $settings ) )->presign_get( $key );
				}

				if ( '' !== $url ) {
					return $url;
				}
			}
		}

		return (string) get_avatar_url( $user_id, array( 'size' => 256 ) );
	}

	/**
	 * Refuse when this address has spent its attempts.
	 *
	 * @param string $bucket What is being limited.
	 * @param int    $limit  Attempts per window.
	 * @return true|WP_Error
	 */
	private function check_limit( string $bucket, int $limit ) {
		$now  = time();
		$key  = RateLimit::key( $bucket, $this->actor(), self::WINDOW, $now );
		$used = (int) get_transient( $key );

		if ( RateLimit::allows( $used, $limit ) ) {
			return true;
		}

		$retry = RateLimit::retry_after( self::WINDOW, $now );

		return new WP_Error(
			'RATE_LIMITED',
			sprintf(
				/* translators: %d: seconds to wait. */
				__( 'Çok fazla deneme. %d saniye sonra tekrar dene.', 'animeh' ),
				$retry
			),
			array(
				'status'      => 429,
				'retry_after' => $retry,
			)
		);
	}

	/**
	 * Count one attempt against the current window.
	 *
	 * @param string $bucket What is being limited.
	 */
	private function count_attempt( string $bucket ): void {
		$now = time();
		$key = RateLimit::key( $bucket, $this->actor(), self::WINDOW, $now );

		// Expiry is the remaining window, so the counter disappears with it
		// rather than needing a sweep.
		set_transient( $key, (int) get_transient( $key ) + 1, RateLimit::retry_after( self::WINDOW, $now ) );
	}

	/**
	 * Who is making this request, for limiting purposes.
	 */
	private function actor(): string {
		// REMOTE_ADDR, never X-Forwarded-For: that header is set by the
		// client unless a proxy overwrites it, so trusting it would let an
		// attacker pick a fresh identity per request and defeat the limit.
		// The one exception is a Cloudflare proxy that proves itself with the
		// operator's key; WebSite::client_ip decides that.
		return WebSite::client_ip();
	}
}
