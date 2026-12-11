#pragma once

#include "input/api/InputAPI.h"
#include "input/api/Controller.h"
#include "input/motion/MotionHandler.h"
#include "DeviceControllerProvider.h"

class DeviceController : public Controller<DeviceControllerProvider>
{
  public:
	DeviceController();

	class ControllerCallbacks
	{
	  public:
		virtual void start_rumble(sint64 duration, float rumble) = 0;
		virtual void stop_rumble() = 0;
		// CemuDS-gcc: any player's vibration, for the devices the GamePad is streamed to.
		virtual void player_rumble(size_t player_index, bool is_on) = 0;
	};

	std::string_view api_name() const override
	{
		static_assert(to_string(InputAPI::Device) == "Device");
		return to_string(InputAPI::Device);
	}

	InputAPI::Type api() const override
	{
		return InputAPI::Device;
	}

	static void set_callbacks(std::shared_ptr<ControllerCallbacks> callbacks);

	bool is_connected() override;

	bool has_rumble() override;

	bool has_motion() override;

	MotionSample get_motion_sample() override;

	ControllerState raw_state() override;

	void start_rumble() override;

	void stop_rumble() override;

	static void player_rumble(size_t player_index, bool is_on);

	static void process_motion(std::chrono::steady_clock::time_point timestamp, float gx, float gy, float gz, float accx, float accy, float accz);

	static void set_motion_enabled(bool enabled);

	// CemuDS-gcc: recentres the motion (the GamePad's position now is "straight ahead").
	static void reset_motion();

	// CemuDS-gcc: the motion comes from the device the GamePad is streamed to.
	static void set_remote(bool remote) { s_is_remote = remote; }
	static bool is_remote() { return s_is_remote; }

	// CemuDS-gcc: a GCC virtual pad of the same player only repeats the console's motion.
	static void set_motion_preferred(bool preferred) { s_is_motion_preferred = preferred; }
	static bool is_motion_preferred() { return s_is_motion_preferred; }

	// CemuDS-gcc: the console's own motor and motion: when the controller has none (automatic), always, or
	// never. A device the GamePad is streamed to is not the console.
	enum class ConsoleUse { Automatic, Always, Never };
	static void set_console_use(ConsoleUse use) { s_console_use = use; }
	static bool is_console_always_used() { return !s_is_remote && s_console_use == ConsoleUse::Always; }
	static bool is_console_never_used() { return !s_is_remote && s_console_use == ConsoleUse::Never; }

	bool has_position() override;
	glm::vec2 get_position() override;
	glm::vec2 get_prev_position() override;
	PositionVisibility GetPositionVisibility() override;

	static void process_touch(sint32 x, sint32 y, bool down);

  private:
	inline static std::atomic_bool s_is_remote{};
	inline static std::atomic_bool s_is_motion_preferred{};
	inline static std::atomic<ConsoleUse> s_console_use{ConsoleUse::Automatic};
	inline static bool s_has_motion{};
	inline static std::mutex s_mutex{};
	inline static WiiUMotionHandler s_motion_handler{};
	inline static std::chrono::steady_clock::time_point s_last_motion_timestamp{};
	inline static std::shared_ptr<ControllerCallbacks> s_callbacks{};
	inline static ControllerState s_raw_state{};
	inline static bool s_touch_down{};
	inline static glm::ivec2 s_touch_position{};
	inline static glm::ivec2 s_prev_touch_position{};
};
