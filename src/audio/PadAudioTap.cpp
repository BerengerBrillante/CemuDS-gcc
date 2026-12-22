// SPDX-License-Identifier: MPL-2.0
#include "PadAudioTap.h"

#include <condition_variable>
#include <deque>
#include <mutex>

namespace PadAudioTap
{
	constexpr size_t kMaxSamples = 48000 / 10 * 2; // 100 ms of stereo: older sound is dropped

	static std::atomic_bool s_active{false};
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

	void Push(const sint16* samples, sint32 frameCount, sint32 channelCount)
	{
		if (channelCount < 1)
			return;
		{
			std::scoped_lock lock(s_mutex);
			for (sint32 i = 0; i < frameCount; ++i)
			{
				const sint16* frame = samples + i * channelCount;
				s_samples.push_back(_swapEndianS16(frame[0]));
				s_samples.push_back(_swapEndianS16(frame[channelCount > 1 ? 1 : 0]));
			}
			while (s_samples.size() > kMaxSamples)
			{
				s_samples.pop_front();
				s_samples.pop_front();
			}
		}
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
