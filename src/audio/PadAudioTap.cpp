// SPDX-License-Identifier: MPL-2.0
#include "PadAudioTap.h"

#include <array>
#include <condition_variable>
#include <deque>
#include <mutex>

namespace PadAudioTap
{
	constexpr size_t kMaxSamples = 48000 / 10 * 2; // 100 ms of stereo: older sound is dropped

	constexpr sint32 kMaxFrames = 48 * 12;

	static std::atomic_bool s_active{false};
	static std::atomic_bool s_wholeGame{true};
	static std::array<sint32, kMaxFrames * 2> s_mix{};
	static std::mutex s_mutex;
	static std::condition_variable s_condition;
	static std::deque<sint16> s_samples;

	void SetActive(bool active)
	{
		std::scoped_lock lock(s_mutex);
		s_samples.clear();
		s_active = active;
	}

	bool IsActive()
	{
		return s_active;
	}

	void SetWholeGame(bool wholeGame)
	{
		s_wholeGame = wholeGame;
	}

	bool IsWholeGame()
	{
		return s_wholeGame;
	}

	void Mix(const sint16* samples, sint32 frameCount, sint32 channelCount)
	{
		if (channelCount < 1 || frameCount > kMaxFrames)
			return;
		for (sint32 i = 0; i < frameCount; ++i)
		{
			const sint16* frame = samples + i * channelCount;
			const auto channel = [&](sint32 index) -> sint32 { return _swapEndianS16(frame[index]); };
			sint32 left = channel(0);
			sint32 right = channelCount > 1 ? channel(1) : left;
			if (channelCount == 6)
			{
				// the voices are often in the centre
				const sint32 centre = channel(2);
				left += (centre + channel(4)) * 7 / 10;
				right += (centre + channel(5)) * 7 / 10;
			}
			s_mix[i * 2] += left;
			s_mix[i * 2 + 1] += right;
		}
	}

	void Push(sint32 frameCount)
	{
		if (frameCount > kMaxFrames)
			return;
		{
			std::scoped_lock lock(s_mutex);
			for (sint32 i = 0; i < frameCount * 2; ++i)
				s_samples.push_back((sint16)std::clamp(s_mix[i], -32768, 32767));
			while (s_samples.size() > kMaxSamples)
			{
				s_samples.pop_front();
				s_samples.pop_front();
			}
		}
		s_mix.fill(0);
		s_condition.notify_one();
	}

	bool Read(sint16* output, sint32 frameCount, sint32 timeoutMs)
	{
		const size_t count = (size_t)frameCount * 2;
		std::unique_lock lock(s_mutex);
		if (!s_condition.wait_for(lock, std::chrono::milliseconds(timeoutMs), [&] { return s_samples.size() >= count; }))
			return false;
		std::copy_n(s_samples.begin(), count, output);
		s_samples.erase(s_samples.begin(), s_samples.begin() + count);
		return true;
	}
} // namespace PadAudioTap
