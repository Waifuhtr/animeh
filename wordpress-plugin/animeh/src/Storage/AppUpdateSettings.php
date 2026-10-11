<?php
/**
 * The newest app version, and where to get it.
 *
 * Set from the Integrations page. Every app older than the version written
 * here shows a screen it cannot get past until it is updated: the link opens
 * the APK in the browser, and installing it over the old one keeps everything.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use Animeh\Support\AppVersion;
use Animeh\Support\PublicUrl;

/**
 * Reads and writes the update setting.
 */
final class AppUpdateSettings {

	public const OPTION = 'animeh_app_update';

	public const MAX_TEXT = 1200;

	/** How to install an APK over the old one, unless something else is written. */
	public const DEFAULT_HELP = "1. \"Güncelle\"ye bas; yeni sürüm (APK) indirilir.\n"
		. "2. İndirme bitince bildirimden ya da İndirilenler klasöründen dosyayı aç.\n"
		. "3. Telefon \"bilinmeyen uygulamalar\" için izin isterse Ayarlar'da tarayıcına izin ver ve geri dön.\n"
		. "4. \"Güncelle\"ye bas. Eski sürümün üstüne kurulur; hesabın, listelerin ve ilerlemen silinmez.";

	/**
	 * @return array{enabled: bool, version: string, url: string, notes: string, help: string}
	 */
	public static function load(): array {
		$stored = get_option( self::OPTION, array() );
		$stored = is_array( $stored ) ? $stored : array();

		return array(
			'enabled' => ! empty( $stored['enabled'] ),
			'version' => AppVersion::normalise( (string) ( $stored['version'] ?? '' ) ),
			'url'     => PublicUrl::http( $stored['url'] ?? '' ),
			'notes'   => self::text( $stored['notes'] ?? '' ),
			'help'    => isset( $stored['help'] ) ? self::text( $stored['help'] ) : self::DEFAULT_HELP,
		);
	}

	/**
	 * @param array<string, mixed> $input Submitted values.
	 * @return array{enabled: bool, version: string, url: string, notes: string, help: string}
	 */
	public static function save( array $input ): array {
		$clean = array(
			'enabled' => ! empty( $input['enabled'] ),
			'version' => AppVersion::normalise( (string) ( $input['version'] ?? '' ) ),
			'url'     => PublicUrl::http( $input['url'] ?? '' ),
			'notes'   => self::text( $input['notes'] ?? '' ),
			'help'    => self::text( $input['help'] ?? '' ),
		);

		if ( '' === $clean['help'] ) {
			$clean['help'] = self::DEFAULT_HELP;
		}

		update_option( self::OPTION, $clean );

		return $clean;
	}

	/**
	 * What the app is told; empty when there is nothing to require.
	 *
	 * @return array<string, string>
	 */
	public static function client_config(): array {
		$settings = self::load();

		if ( ! $settings['enabled'] || '' === $settings['version'] || '' === $settings['url'] ) {
			return array();
		}

		return array(
			'latest_version' => $settings['version'],
			'url'            => $settings['url'],
			'notes'          => $settings['notes'],
			'help'           => $settings['help'],
		);
	}

	/**
	 * @param mixed $raw Value.
	 */
	private static function text( $raw ): string {
		$text = trim( wp_strip_all_tags( (string) $raw ) );

		return function_exists( 'mb_substr' ) ? mb_substr( $text, 0, self::MAX_TEXT ) : substr( $text, 0, self::MAX_TEXT );
	}
}
