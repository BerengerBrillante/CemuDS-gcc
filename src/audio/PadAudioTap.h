// SPDX-License-Identifier: MPL-2.0
#pragma once

// CemuDS-gcc: the GamePad's sound, for the device that plays as the GamePad over the network.
// While it is active the sound goes there and not to this console's speakers.
namespace PadAudioTap
{
	void SetActive(bool active);
	bool IsActive();

	// samples: big-endian, interleaved; channelCount 2 or 6 (the front left and right are kept)
	void Push(const sint16* samples, sint32 frameCount, sint32 channelCount);

	// Waits up to timeoutMs for frameCount stereo frames. False if there are not enough yet.
	bool Read(sint16* output, sint32 frameCount, sint32 timeoutMs);
} // namespace PadAudioTap
