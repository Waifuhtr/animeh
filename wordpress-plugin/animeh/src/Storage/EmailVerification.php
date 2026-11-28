<?php
/**
 * Email verification for accounts opened in the app.
 *
 * An account is unverified only when its `animeh_email_verified` meta is the
 * string "0". Accounts from before this existed have no such meta and count
 * as verified, so turning the feature on locks nobody out. Administrators and
 * moderators are never asked, and are never swept.
 *
 * A second meta marks accounts that have *never* been verified since sign-up.
 * Only those are deleted after the grace period: someone who changes their
 * address and does not confirm the new one is asked again, but keeps their
 * account and history.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use Animeh\Rest\Permissions;
use Animeh\Support\EmailCode;
use WP_Error;
use WP_User;

/**
 * Codes, state and the sweep.
 */
final class EmailVerification {

	/** Option: whether new accounts must verify. On by default. */
	public const ENABLED_OPTION = 'animeh_email_verification';

	/** User meta: "0" while unverified, "1" once verified. */
	public const VERIFIED_META = 'animeh_email_verified';

	/** User meta: set at sign-up, cleared on verification. */
	public const NEW_ACCOUNT_META = 'animeh_email_unverified_signup';

	/** User meta holding the code state (see EmailCode). */
	public const CODE_META = 'animeh_email_code';

	/** Days an account may stay unverified before it is deleted. */
	public const GRACE_DAYS = 7;

	/** Accounts removed per sweep, so one run cannot time out. */
	private const SWEEP_BATCH = 200;

	/**
	 * Whether verification is required.
	 */
	public static function enabled(): bool {
		return (bool) get_option( self::ENABLED_OPTION, true );
	}

	/**
	 * Whether this account is exempt: anyone who can run or moderate the site.
	 *
	 * @param int $user_id Account.
	 */
	public static function is_exempt( int $user_id ): bool {
		return user_can( $user_id, 'manage_options' )
			|| user_can( $user_id, Permissions::CAPABILITY )
			|| user_can( $user_id, Permissions::MODERATE );
	}

	/**
	 * Whether this account must verify before it may sign in.
	 *
	 * @param int $user_id Account.
	 */
	public static function is_pending( int $user_id ): bool {
		if ( $user_id <= 0 || ! self::enabled() ) {
			return false;
		}

		if ( '0' !== (string) get_user_meta( $user_id, self::VERIFIED_META, true ) ) {
			return false;
		}

		return ! self::is_exempt( $user_id );
	}

	/**
	 * Whether the address on file has been confirmed (for the user payload).
	 *
	 * @param int $user_id Account.
	 */
	public static function is_verified( int $user_id ): bool {
		return '0' !== (string) get_user_meta( $user_id, self::VERIFIED_META, true ) || self::is_exempt( $user_id );
	}

	/**
	 * Mark a brand-new account as waiting for its first verification.
	 *
	 * @param int $user_id Account.
	 */
	public static function mark_new_account( int $user_id ): void {
		update_user_meta( $user_id, self::VERIFIED_META, '0' );
		update_user_meta( $user_id, self::NEW_ACCOUNT_META, '1' );
	}

	/**
	 * Ask an existing account to confirm a changed address.
	 *
	 * @param int $user_id Account.
	 */
	public static function mark_changed_address( int $user_id ): void {
		if ( self::is_exempt( $user_id ) ) {
			return;
		}

		update_user_meta( $user_id, self::VERIFIED_META, '0' );
		delete_user_meta( $user_id, self::CODE_META );
	}

	/**
	 * Mark the address confirmed.
	 *
	 * @param int $user_id Account.
	 */
	public static function mark_verified( int $user_id ): void {
		update_user_meta( $user_id, self::VERIFIED_META, '1' );
		delete_user_meta( $user_id, self::NEW_ACCOUNT_META );

		$state = self::state( $user_id );
		unset( $state['hash'], $state['expires'], $state['attempts'] );
		update_user_meta( $user_id, self::CODE_META, $state );
	}

	/**
	 * Send a code, unless the account has to wait.
	 *
	 * @param int  $user_id   Account.
	 * @param bool $only_if_none Skip sending when a live code is already out.
	 * @return array{sent: bool, retry_after: int, error: string}
	 */
	public static function send_code( int $user_id, bool $only_if_none = false ): array {
		$user = get_userdata( $user_id );
		if ( ! $user instanceof WP_User ) {
			return array( 'sent' => false, 'retry_after' => 0, 'error' => 'no_user' );
		}

		$now   = time();
		$state = self::state( $user_id );

		if ( $only_if_none && EmailCode::has_live_code( $state, $now ) ) {
			return array( 'sent' => false, 'retry_after' => EmailCode::wait_before_send( $state, $now ), 'error' => '' );
		}

		$wait = EmailCode::wait_before_send( $state, $now );
		if ( $wait > 0 ) {
			return array( 'sent' => false, 'retry_after' => $wait, 'error' => 'cooldown' );
		}

		$code = EmailCode::generate();
		$site = Mailer::from_name( '' );

		$sent = Mailer::send(
			(string) $user->user_email,
			sprintf( /* translators: 1: code, 2: site name. */ __( '%1$s — %2$s doğrulama kodun', 'animeh' ), $code, $site ),
			self::html( $site, (string) $user->display_name, $code ),
			self::text( $site, $code )
		);

		if ( $sent instanceof WP_Error ) {
			return array( 'sent' => false, 'retry_after' => 0, 'error' => $sent->get_error_message() );
		}

		// Stored only once the mail is out: a failed send must not burn one
		// of the hour's five, or a broken mail server locks people out.
		update_user_meta( $user_id, self::CODE_META, EmailCode::issue( $state, $code, self::secret(), $user_id, $now ) );

		return array( 'sent' => true, 'retry_after' => EmailCode::COOLDOWN, 'error' => '' );
	}

	/**
	 * Check a code.
	 *
	 * @param int    $user_id Account.
	 * @param string $guess   What was typed.
	 * @return array{result: string, attempts_left: int}
	 */
	public static function verify( int $user_id, string $guess ): array {
		$checked = EmailCode::check( self::state( $user_id ), $guess, self::secret(), $user_id, time() );

		if ( 'ok' === $checked['result'] ) {
			self::mark_verified( $user_id );
		} else {
			update_user_meta( $user_id, self::CODE_META, $checked['state'] );
		}

		return array( 'result' => $checked['result'], 'attempts_left' => $checked['attempts_left'] );
	}

	/**
	 * Seconds until this account may be sent another code.
	 *
	 * @param int $user_id Account.
	 */
	public static function retry_after( int $user_id ): int {
		return EmailCode::wait_before_send( self::state( $user_id ), time() );
	}

	/**
	 * Delete accounts that never verified within the grace period.
	 *
	 * @return int Accounts deleted.
	 */
	public static function sweep(): int {
		if ( ! self::enabled() ) {
			return 0;
		}

		$days = (int) apply_filters( 'animeh_unverified_grace_days', self::GRACE_DAYS );
		if ( $days < 1 ) {
			return 0;
		}

		$cutoff = gmdate( 'Y-m-d H:i:s', time() - $days * DAY_IN_SECONDS );

		$ids = get_users(
			array(
				'fields'     => 'ID',
				'number'     => self::SWEEP_BATCH,
				'meta_query' => array(
					'relation' => 'AND',
					array( 'key' => self::NEW_ACCOUNT_META, 'value' => '1' ),
					array( 'key' => self::VERIFIED_META, 'value' => '0' ),
				),
				'date_query' => array(
					array( 'before' => $cutoff, 'inclusive' => true, 'column' => 'user_registered' ),
				),
			)
		);

		if ( ! is_array( $ids ) || array() === $ids ) {
			return 0;
		}

		if ( ! function_exists( 'wp_delete_user' ) ) {
			require_once ABSPATH . 'wp-admin/includes/user.php';
		}

		$deleted = 0;

		foreach ( $ids as $id ) {
			$id = (int) $id;

			// Checked again per account: a role can change after sign-up, and
			// the promise is that no administrator is ever swept.
			if ( $id <= 0 || self::is_exempt( $id ) ) {
				continue;
			}

			if ( wp_delete_user( $id ) ) {
				++$deleted;
			}
		}

		if ( $deleted > 0 ) {
			( new LogRepository() )->record( 'info', 'AUTH_UNVERIFIED_SWEPT', 'Doğrulanmamış hesaplar silindi', array( 'count' => $deleted ) );
		}

		return $deleted;
	}

	/**
	 * Stored code state.
	 *
	 * @param int $user_id Account.
	 * @return array<string, mixed>
	 */
	private static function state( int $user_id ): array {
		$state = get_user_meta( $user_id, self::CODE_META, true );

		return is_array( $state ) ? $state : array();
	}

	/**
	 * The key codes are hashed with.
	 */
	private static function secret(): string {
		return wp_salt( 'auth' );
	}

	/**
	 * The HTML body.
	 *
	 * @param string $site Site name.
	 * @param string $name Display name.
	 * @param string $code Code.
	 */
	private static function html( string $site, string $name, string $code ): string {
		$minutes = (int) ( EmailCode::TTL / 60 );

		$body = '<p>' . sprintf( /* translators: %s: display name. */ esc_html__( 'Merhaba %s,', 'animeh' ), esc_html( $name ) ) . '</p>'
			. '<p>' . esc_html__( 'Hesabını etkinleştirmek için bu kodu uygulamaya gir:', 'animeh' ) . '</p>'
			. '<p style="font-size:32px;letter-spacing:8px;font-weight:bold;text-align:center;background:#241d2e;padding:14px;border-radius:8px;margin:16px 0">' . esc_html( $code ) . '</p>'
			. '<p style="color:#b9aec4;font-size:13px">'
			. sprintf( /* translators: %d: minutes. */ esc_html__( 'Kod %d dakika geçerlidir. Bu kaydı sen yapmadıysan bu e-postayı yok sayabilirsin; doğrulanmayan hesaplar birkaç gün içinde kendiliğinden silinir.', 'animeh' ), $minutes )
			. '</p>';

		return Mailer::layout( $site, $body );
	}

	/**
	 * The plain-text body.
	 *
	 * @param string $site Site name.
	 * @param string $code Code.
	 */
	private static function text( string $site, string $code ): string {
		return sprintf(
			/* translators: 1: site name, 2: code, 3: minutes. */
			__( "%1\$s doğrulama kodun: %2\$s\n\nKod %3\$d dakika geçerlidir. Bu kaydı sen yapmadıysan bu e-postayı yok sayabilirsin.", 'animeh' ),
			$site,
			$code,
			(int) ( EmailCode::TTL / 60 )
		);
	}
}
