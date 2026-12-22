// SPDX-License-Identifier: MPL-2.0
#pragma once

// CemuDS-gcc: the sound for the device that plays as the GamePad over the network. The sound
// follows the image: the GamePad's goes to the device, or the TV's when the screens are swapped,
// and the other one stays on this console. With "whole game" the device plays both, as many
// games leave the GamePad silent.
namespace PadAudioTap
{
	void SetActive(bool active);
	bool IsActive();
	void SetWholeGame(bool wholeGame);
	bool IsWholeGame();

	// Mixes a block into the current frame, as stereo. samples: big-endian, interleaved;
	// channelCount 1, 2 or 6 (left, right, centre, low, back left, back right)
	void Mix(const sint16* samples, sint32 frameCount, sint32 channelCount);
	// Gives the current frame to Read. Mix and Push are called by the game's audio thread only.
	void Push(sint32 frameCount);

	// Waits up to timeoutMs for frameCount stereo frames. False if there are not enough yet.
	bool Read(sint16* output, sint32 frameCount, sint32 timeoutMs);
} // namespace PadAudioTap
