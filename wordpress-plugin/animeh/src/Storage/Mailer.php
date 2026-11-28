<?php
/**
 * Getting mail out of a host that has switched PHP's mail() off.
 *
 * The live host disables `mail()` (it is in `disable_functions`), so every
 * `wp_mail()` on that site failed — including WordPress's own password-reset
 * mail — with "Call to undefined function mail()". The host's own Exim does
 * accept unauthenticated submissions from 127.0.0.1, which is exactly what
 * `mail()` would have handed it, so when `mail()` is missing PHPMailer is
 * pointed at localhost:25 instead. Nothing is configured and no password is
 * involved.
 *
 * It only steps in when PHPMailer is still on its default transport: an SMTP
 * plugin that has set its own mailer is left alone.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use WP_Error;

/**
 * Mail transport and sender address.
 */
final class Mailer {

	/**
	 * Option overriding the sender address.
	 */
	public const FROM_OPTION = 'animeh_mail_from';

	/**
	 * Hook the transport and the sender.
	 */
	public static function register(): void {
		// Early, so an SMTP plugin running at the default priority still wins.
		add_action( 'phpmailer_init', array( self::class, 'configure' ), 5 );
		add_filter( 'wp_mail_from', array( self::class, 'from_address' ), 5 );
		add_filter( 'wp_mail_from_name', array( self::class, 'from_name' ), 5 );
	}

	/**
	 * Whether PHP can send by itself.
	 */
	public static function php_mail_available(): bool {
		if ( ! function_exists( 'mail' ) ) {
			return false;
		}

		$disabled = array_map( 'trim', explode( ',', (string) ini_get( 'disable_functions' ) ) );

		return ! in_array( 'mail', $disabled, true );
	}

	/**
	 * `phpmailer_init`: fall back to the local MTA when mail() is gone.
	 *
	 * @param object $mailer PHPMailer instance.
	 */
	public static function configure( $mailer ): void {
		if ( ! is_object( $mailer ) ) {
			return;
		}

		// Bounces go to the address the mail claims to be from, which on this
		// site forwards somewhere a person reads, rather than to the cPanel
		// account's own system mailbox.
		if ( property_exists( $mailer, 'Sender' ) && '' === (string) $mailer->Sender && property_exists( $mailer, 'From' ) ) {
			$mailer->Sender = (string) $mailer->From;
		}

		if ( 'mail' !== (string) ( $mailer->Mailer ?? '' ) || self::php_mail_available() ) {
			return;
		}

		/**
		 * Whether to submit to the local MTA when PHP's mail() is disabled.
		 *
		 * @param bool $enabled Default true.
		 */
		if ( ! apply_filters( 'animeh_mail_local_smtp', true ) ) {
			return;
		}

		$mailer->isSMTP();
		$mailer->Host        = 'localhost';
		$mailer->Port        = 25;
		$mailer->SMTPAuth    = false;
		$mailer->SMTPAutoTLS = false;
		$mailer->SMTPSecure  = '';
		$mailer->Timeout     = 15;
	}

	/**
	 * The default sender: `noreply@` this site's host.
	 */
	public static function default_from(): string {
		$host = (string) wp_parse_url( home_url(), PHP_URL_HOST );
		$host = preg_replace( '/^www\./i', '', $host );

		return 'noreply@' . ( '' !== $host ? $host : 'localhost' );
	}

	/**
	 * The sender in use.
	 */
	public static function from(): string {
		$stored = sanitize_email( (string) get_option( self::FROM_OPTION, '' ) );

		return '' !== $stored ? $stored : self::default_from();
	}

	/**
	 * `wp_mail_from`: replace WordPress's made-up `wordpress@` address.
	 *
	 * That address has no mailbox behind it, so anything that bounced or was
	 * replied to vanished. An address someone else set is kept.
	 *
	 * @param string $address Address so far.
	 */
	public static function from_address( $address ): string {
		$address = (string) $address;

		if ( '' === $address || 0 === stripos( $address, 'wordpress@' ) ) {
			return self::from();
		}

		return $address;
	}

	/**
	 * `wp_mail_from_name`: the site's name instead of "WordPress".
	 *
	 * @param string $name Name so far.
	 */
	public static function from_name( $name ): string {
		$name = (string) $name;

		if ( '' === $name || 'WordPress' === $name ) {
			$site = trim( wp_specialchars_decode( (string) get_bloginfo( 'name' ), ENT_QUOTES ) );
			return '' !== $site ? $site : 'Animeh';
		}

		return $name;
	}

	/**
	 * Send an HTML mail with a plain-text alternative.
	 *
	 * @param string $to      Recipient.
	 * @param string $subject Subject.
	 * @param string $html    HTML body.
	 * @param string $text    Plain body.
	 * @return true|WP_Error
	 */
	public static function send( string $to, string $subject, string $html, string $text ) {
		$failure = null;

		$on_fail = static function ( $error ) use ( &$failure ): void {
			$failure = $error;
		};
		$alt     = static function ( $mailer ) use ( $text ): void {
			if ( is_object( $mailer ) && property_exists( $mailer, 'AltBody' ) ) {
				$mailer->AltBody = $text;
			}
		};

		add_action( 'wp_mail_failed', $on_fail );
		add_action( 'phpmailer_init', $alt, 20 );

		try {
			$sent = wp_mail( $to, $subject, $html, array( 'Content-Type: text/html; charset=UTF-8' ) );
		} catch ( \Throwable $e ) {
			$sent    = false;
			$failure = new WP_Error( 'MAIL_FAILED', $e->getMessage() );
		} finally {
			remove_action( 'wp_mail_failed', $on_fail );
			remove_action( 'phpmailer_init', $alt, 20 );
		}

		if ( $sent ) {
			return true;
		}

		$message = $failure instanceof WP_Error ? $failure->get_error_message() : __( 'E-posta gönderilemedi.', 'animeh' );

		( new LogRepository() )->record( 'error', 'MAIL_FAILED', 'E-posta gönderilemedi', array( 'error' => $message ) );

		return new WP_Error( 'MAIL_FAILED', $message, array( 'status' => 502 ) );
	}

	/**
	 * The admin page's test button.
	 *
	 * @param string $to Recipient.
	 * @return true|WP_Error
	 */
	public static function send_test( string $to ) {
		$site = self::from_name( '' );

		return self::send(
			$to,
			sprintf( /* translators: %s: site name. */ __( '%s test e-postası', 'animeh' ), $site ),
			self::layout(
				$site,
				'<p>' . esc_html__( 'Bu bir test e-postasıdır. Bunu görüyorsan sitenin e-posta gönderimi çalışıyor.', 'animeh' ) . '</p>'
			),
			__( 'Bu bir test e-postasıdır. Bunu görüyorsan sitenin e-posta gönderimi çalışıyor.', 'animeh' )
		);
	}

	/**
	 * The shared look of every mail this plugin sends.
	 *
	 * Inline styles only: mail clients strip `<style>` blocks unpredictably.
	 *
	 * @param string $site Site name.
	 * @param string $body Inner HTML (already escaped).
	 */
	public static function layout( string $site, string $body ): string {
		return '<!doctype html><html><body style="margin:0;padding:24px 12px;background:#0f0c13">'
			. '<div style="font-family:Arial,Helvetica,sans-serif;max-width:460px;margin:0 auto;padding:24px;background:#16121c;color:#f3eef7;border-radius:12px;line-height:1.5">'
			. '<h2 style="margin:0 0 12px;font-size:20px">' . esc_html( $site ) . '</h2>'
			. $body
			. '</div></body></html>';
	}
}
