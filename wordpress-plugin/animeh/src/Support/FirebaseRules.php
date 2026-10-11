<?php
/**
 * The Realtime Database rules the watch party needs.
 *
 * Kept here, in one place, so the copy in the setup guide, the copy pushed
 * from the settings page and the copy the app is written against cannot drift
 * apart. Every room path is listed and typed; anything not listed is refused.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Builds the rules document.
 */
final class FirebaseRules {

	/**
	 * The rules, as the JSON Firebase expects.
	 */
	public static function json(): string {
		$encoded = json_encode( self::rules(), JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES );

		return false === $encoded ? '{}' : $encoded;
	}

	/**
	 * @return array<string, mixed>
	 */
	public static function rules(): array {
		$uid    = array( '.validate' => 'newData.isString() && newData.val().length <= 32' );
		$name   = array( '.validate' => 'newData.isString() && newData.val().length <= 64' );
		$avatar = array( '.validate' => 'newData.isString() && newData.val().length <= 512' );
		$number = array( '.validate' => 'newData.isNumber()' );
		$id     = array( '.validate' => 'newData.isString() && newData.val().length <= 40' );
		$flag   = array( '.validate' => 'newData.isBoolean()' );
		$no     = array( '.validate' => false );

		return array(
			'rules' => array(
				'rooms'  => array(
					'$code' => array(
						'.read'     => 'auth == null',
						'.write'    => 'auth == null',

						'state'     => array(
							'.validate'  => "newData.hasChildren(['positionMs', 'playing', 'by'])",
							'positionMs' => array( '.validate' => 'newData.isNumber() && newData.val() >= 0' ),
							'playing'    => $flag,
							'by'         => $uid,
							'at'         => $number,
							'episodeId'  => $number,
							'$other'     => $no,
						),

						'members'   => array(
							'$uid' => array(
								'.validate' => "newData.hasChildren(['uid', 'name'])",
								'uid'       => $uid,
								'name'      => $name,
								'avatar'    => $avatar,
								'at'        => $number,
								'$other'    => $no,
							),
						),

						'chat'      => array(
							'$message' => array(
								'.validate' => "newData.hasChildren(['uid', 'name', 'text'])",
								'uid'       => $uid,
								'name'      => $name,
								'avatar'    => $avatar,
								'text'      => array( '.validate' => 'newData.isString() && newData.val().length <= 500' ),
								'at'        => $number,
								'$other'    => $no,
							),
						),

						// A floating reaction: a standard emoji or `:name:`.
						'reactions' => array(
							'$reaction' => array(
								'.validate' => "newData.hasChildren(['uid', 'emoji'])",
								'uid'       => $uid,
								'name'      => $name,
								'emoji'     => array( '.validate' => 'newData.isString() && newData.val().length <= 40' ),
								'at'        => $number,
								'$other'    => $no,
							),
						),

						// The room's shared ad break: everyone stops together and
						// carries on when everyone is done.
						'ad'        => array(
							'.validate'  => "newData.hasChildren(['id', 'by'])",
							'id'         => $id,
							'by'         => $uid,
							'at'         => $number,
							'positionMs' => $number,
							'episodeId'  => $number,
							'done'       => array( '$uid' => $flag ),
							'$other'     => $no,
						),

						// "Hazır mısın?": who asked, who answered, and when the
						// count-down started.
						'ready'     => array(
							'.validate'  => "newData.hasChildren(['id', 'by'])",
							'id'         => $id,
							'by'         => $uid,
							'name'       => $name,
							'at'         => $number,
							'positionMs' => $number,
							'episodeId'  => $number,
							'ok'         => array( '$uid' => $flag ),
							'go'         => $number,
							'$other'     => $no,
						),

						'$other'    => $no,
					),
				),
				'$other' => array(
					'.read'  => false,
					'.write' => false,
				),
			),
		);
	}
}
