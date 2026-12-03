#include "input/emulated/EmulatedController.h"

#include "input/api/Controller.h"

#if __ANDROID__
#include "input/api/Device/DeviceController.h"
#endif

#if HAS_WIIMOTE
#include "input/api/Wiimote/NativeWiimoteController.h"
#endif

std::string_view EmulatedController::type_to_string(Type type)
{
	switch (type)
	{
	case VPAD: return "Wii U GamePad";
	case Pro: return "Wii U Pro Controller";
	case Classic: return "Wii U Classic Controller";
	case Wiimote: return "Wiimote";
	}

	throw std::runtime_error(fmt::format("unknown emulated controller: {}", stdx::to_underlying(type)));
}

EmulatedController::Type EmulatedController::type_from_string(std::string_view str)
{
	if (str == "Wii U GamePad")
		return VPAD;
	else if (str == "Wii U Pro Controller")
		return Pro;
	else if (str == "Wii U Classic Controller")
		return Classic;
	else if (str == "Wiimote")
		return Wiimote;

	throw std::runtime_error(fmt::format("unknown emulated controller: {}", str));
}

EmulatedController::EmulatedController(size_t player_index)
	: m_player_index(player_index)
{
}

void EmulatedController::calibrate()
{
	std::shared_lock lock(m_mutex);
	for (const auto& controller : m_controllers)
	{
		controller->calibrate();
	}
}

void EmulatedController::connect()
{
	std::shared_lock lock(m_mutex);
	for (const auto& controller : m_controllers)
	{
		controller->connect();
	}
}

void EmulatedController::update()
{
	std::shared_lock lock(m_mutex);
	for(const auto& controller : m_controllers)
	{
		controller->update();
	}
}

void EmulatedController::controllers_update_states()
{
	m_tapLatched.store(m_tapPending.exchange(0, std::memory_order_acq_rel), std::memory_order_release);
	std::shared_lock lock(m_mutex);
	for (const auto& controller : m_controllers)
	{
		controller->update_state();
	}
}

void EmulatedController::start_rumble()
{
#if __ANDROID__
	// CemuDS-gcc: games ask again on every frame. Android restarts the motor each time, which never
	// lets it reach its strength: one start is enough, renewed before its 5 seconds run out.
	const auto now = std::chrono::steady_clock::now();
	if (m_rumble && now - m_last_rumble_start < std::chrono::seconds(4))
		return;
	m_last_rumble_start = now;
	if (!m_rumble)
		DeviceController::player_rumble(m_player_index, true);
#endif
	m_rumble = true;
	std::shared_lock lock(m_mutex);
#if __ANDROID__
	// CemuDS-gcc: each controller has its own motor. The console's is for the player who holds it, when
	// their controller has none (or has its vibration at 0).
	bool has_own_motor = false;
	bool has_console = false;
	for (const auto& controller : m_controllers)
	{
		if (controller->api() == InputAPI::Device)
			has_console = true;
		else if (controller->api() != InputAPI::Android)
			controller->start_rumble();
		else if (is_mapped(controller) && controller->has_rumble() && controller->get_settings().rumble > 0.0f)
		{
			has_own_motor = true;
			controller->start_rumble();
		}
	}
	if (has_own_motor && !DeviceController::is_remote() && !DeviceController::is_console_always_used())
		return;
	for (const auto& controller : m_controllers)
	{
		const bool is_console = controller->api() == InputAPI::Device;
		const bool is_pad_without_motor = !has_console && controller->api() == InputAPI::Android &&
			is_mapped(controller) && !controller->has_rumble();
		if ((is_console && !DeviceController::is_console_never_used()) || is_pad_without_motor)
			controller->start_rumble();
	}
#else
	for (const auto& controller : m_controllers)
		controller->start_rumble();
#endif
}

void EmulatedController::stop_rumble()
{
	if (!m_rumble)
		return;

	m_rumble = false;
#if __ANDROID__
	DeviceController::player_rumble(m_player_index, false);
#endif

	std::shared_lock lock(m_mutex);
	for (const auto& controller : m_controllers)
	{
#if __ANDROID__
		// CemuDS-gcc: not the motor of another player's controller
		if (controller->api() == InputAPI::Android && !is_mapped(controller))
			continue;
#endif
		controller->stop_rumble();
	}
}

bool EmulatedController::is_battery_low() const
{
	std::shared_lock lock(m_mutex);
	return std::any_of(m_controllers.cbegin(), m_controllers.cend(), [](const auto& c) {return c->has_low_battery(); });
}

bool EmulatedController::has_motion() const
{
	std::shared_lock lock(m_mutex);
	return std::any_of(m_controllers.cbegin(), m_controllers.cend(), [](const auto& c) {
#if __ANDROID__
		if (c->api() == InputAPI::Device && DeviceController::is_console_never_used())
			return false;
#endif
		return c->use_motion();
	});
}

MotionSample EmulatedController::get_motion_data() const
{
	std::shared_lock lock(m_mutex);
#if __ANDROID__
	// CemuDS-gcc: while the GamePad is streamed to another device, that device's motion
	// wins over any other controller of the same player (e.g. a GCC virtual pad).
	// So does the console's own sensor over a GCC virtual pad that repeats it.
	const bool is_console_allowed = !DeviceController::is_console_never_used();
	if (DeviceController::is_remote() || DeviceController::is_console_always_used() ||
		(is_console_allowed && DeviceController::is_motion_preferred()))
	{
		for (const auto& controller : m_controllers)
		{
			if (controller->api() == InputAPI::Device && controller->use_motion())
				return controller->get_motion_sample();
		}
	}
	for (const auto& controller : m_controllers)
	{
		if (controller->use_motion() && is_mapped(controller))
			return controller->get_motion_sample();
	}
	// The console's own sensor, for the player who holds it. A controller only looked at in the
	// settings may be another player's: never its motion.
	for (const auto& controller : m_controllers)
	{
		if (is_console_allowed && controller->api() == InputAPI::Device && controller->use_motion())
			return controller->get_motion_sample();
	}
#else
	for (const auto& controller : m_controllers)
	{
		if (controller->use_motion())
			return controller->get_motion_sample();
	}
#endif

	return {};
}

bool EmulatedController::is_motion_from_wiimote() const
{
	std::shared_lock lock(m_mutex);
	for (const auto& controller : m_controllers)
	{
		if (controller->use_motion())
			return controller->api() == InputAPI::Wiimote;
	}
	return false;
}

bool EmulatedController::has_second_motion() const
{
	int motion = 0;
	std::shared_lock lock(m_mutex);
	for(const auto& controller : m_controllers)
	{
		if(controller->use_motion())
		{
			// if wiimote has nunchuck connected, we use its acceleration
            #if HAS_WIIMOTE
            if(controller->api() == InputAPI::Wiimote)
			{
				if(((NativeWiimoteController*)controller.get())->get_extension() == NativeWiimoteController::Nunchuck)
				{
					return true;
				}
			}
            #endif
#if __ANDROID__
			continue; // CemuDS-gcc: the Nunchuk never gets the motion of a second controller
#endif
			motion++;
		}
	}

	return motion >= 2;
}

MotionSample EmulatedController::get_second_motion_data() const
{
	int motion = 0;
	std::shared_lock lock(m_mutex);
	for (const auto& controller : m_controllers)
	{
		if (controller->use_motion())
		{
			// if wiimote has nunchuck connected, we use its acceleration
            #if HAS_WIIMOTE
			if (controller->api() == InputAPI::Wiimote)
			{
				if (((NativeWiimoteController*)controller.get())->get_extension() == NativeWiimoteController::Nunchuck)
				{
					return ((NativeWiimoteController*)controller.get())->get_nunchuck_motion_sample();
				}
			}
			#endif

#if __ANDROID__
			continue; // CemuDS-gcc: the Nunchuk never gets the motion of a second controller
#endif
			motion++;
			if(motion == 2)
			{
				return controller->get_motion_sample();
			}
		}
	}

	return {};
}

bool EmulatedController::has_position() const
{
	std::shared_lock lock(m_mutex);
	return std::any_of(m_controllers.cbegin(), m_controllers.cend(), [](const auto& c) {return c->has_position(); });
}

glm::vec2 EmulatedController::get_position() const
{
	std::shared_lock lock(m_mutex);
	for (const auto& controller : m_controllers)
	{
		if (controller->has_position())
			return controller->get_position();
	}

	return {};
}

glm::vec2 EmulatedController::get_prev_position() const
{
	std::shared_lock lock(m_mutex);
	for (const auto& controller : m_controllers)
	{
		if (controller->has_position())
			return controller->get_prev_position();
	}

	return {};
}

PositionVisibility EmulatedController::GetPositionVisibility() const
{
	std::shared_lock lock(m_mutex);
	for (const auto& controller : m_controllers)
	{
		if (controller->has_position())
			return controller->GetPositionVisibility();
	}
	return PositionVisibility::NONE;
}

void EmulatedController::add_controller(std::shared_ptr<ControllerBase> controller)
{
	controller->connect();

    #if HAS_WIIMOTE
    if (const auto wiimote = std::dynamic_pointer_cast<NativeWiimoteController>(controller)) {
		wiimote->set_player_index(m_player_index);
	}
    #endif
	std::scoped_lock lock(m_mutex);
	m_controllers.emplace_back(std::move(controller));
}

void EmulatedController::remove_controller(const std::shared_ptr<ControllerBase>& controller)
{
	std::scoped_lock lock(m_mutex);
	const auto it = std::find(m_controllers.cbegin(), m_controllers.cend(), controller);
	if (it != m_controllers.cend())
	{
		m_controllers.erase(it);

		for(auto m = m_mappings.begin(); m != m_mappings.end();)
		{
			if(auto mc = m->second.controller.lock())
			{
				if(*mc == *controller)
				{
					m = m_mappings.erase(m);
					continue;
				}
			}

			++m;
		}
	}
}

bool EmulatedController::is_mapped(const std::shared_ptr<ControllerBase>& controller) const
{
	return std::any_of(m_mappings.cbegin(), m_mappings.cend(), [&](const auto& m) {
		return m.second.controller.lock() == controller;
	});
}

void EmulatedController::clear_controllers()
{
	std::scoped_lock lock(m_mutex);
	m_controllers.clear();
}

float EmulatedController::get_axis_value(uint64 mapping) const
{
	std::shared_lock lock(m_mutex);
	const auto overriddenAxisMappingIt = m_overriddenAxisMappings.find(mapping);
	if (overriddenAxisMappingIt != m_overriddenAxisMappings.cend() && overriddenAxisMappingIt->second != 0.0f)
	{
		return overriddenAxisMappingIt->second;
	}

	const auto it = m_mappings.find(mapping);
	if (it != m_mappings.cend())
	{
		if (const auto controller = it->second.controller.lock()) {
			return controller->get_axis_value(it->second.button);
		}
	}

	return 0;
}

void EmulatedController::set_button_value(uint64 mapping, bool value)
{
	m_overriddenButtonMappings[mapping] = value;
	if (value && mapping < 64)
		m_tapPending.fetch_or(1ull << mapping, std::memory_order_acq_rel);

}
void EmulatedController::set_axis_value(uint64 mapping, float value)
{
	m_overriddenAxisMappings[mapping] = value;
}

bool EmulatedController::is_mapping_down(uint64 mapping) const
{
	std::shared_lock lock(m_mutex);
	const auto overriddenButtonMappingIt = m_overriddenButtonMappings.find(mapping);
	if (overriddenButtonMappingIt != m_overriddenButtonMappings.cend() && overriddenButtonMappingIt->second)
	{
		return true;
	}
	if (mapping < 64 && (m_tapLatched.load(std::memory_order_acquire) >> mapping) & 1)
		return true;

	const auto it = m_mappings.find(mapping);
	if (it != m_mappings.cend())
	{
		if (const auto controller = it->second.controller.lock())
			return controller->get_state().buttons.GetButtonState(it->second.button);
	}
	return false;
}


std::string EmulatedController::get_mapping_name(uint64 mapping) const
{
	std::shared_lock lock(m_mutex);
	const auto it = m_mappings.find(mapping);
	if (it != m_mappings.cend())
	{
		if (const auto controller = it->second.controller.lock()) {
			return controller->get_button_name(it->second.button);
		}
	}

	return {};
}

std::shared_ptr<ControllerBase> EmulatedController::get_mapping_controller(uint64 mapping) const
{
	std::shared_lock lock(m_mutex);
	const auto it = m_mappings.find(mapping);
	if (it != m_mappings.cend())
	{
		if (const auto controller = it->second.controller.lock()) {
			return controller;
		}
	}

	return {};
}

void EmulatedController::delete_mapping(uint64 mapping)
{
	std::scoped_lock lock(m_mutex);
	m_mappings.erase(mapping);
}

void EmulatedController::clear_mappings()
{
	std::scoped_lock lock(m_mutex);
	m_mappings.clear();
}

void EmulatedController::set_mapping(uint64 mapping, const std::shared_ptr<ControllerBase>& controller,
                                     uint64 button)
{
	std::scoped_lock lock(m_mutex);
	m_mappings[mapping] = { controller, button };
}

bool EmulatedController::operator==(const EmulatedController& o) const
{
	return type() == o.type() && m_player_index == o.m_player_index;
}

bool EmulatedController::operator!=(const EmulatedController& o) const
{
	return !(*this == o);
}
