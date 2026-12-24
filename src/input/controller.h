// Adaptado de samples/input/input/controller.h (OpenOrbis-PS4-Toolchain).
// API real: orbis/Pad.h + orbis/UserService.h (scePadInit/scePadOpen/scePadReadState).
#include <orbis/Pad.h>
#include <orbis/UserService.h>

#ifndef CONTROLLER_H
#define CONTROLLER_H

class Controller
{
	int pad = -1;
	int userID = -1;
	bool initialized = false;
	int buttonState = 0;

	void setButtonState(int state);

public:
	Controller();
	~Controller();

	bool Init(int controllerUserID);
	bool IsInitialized() const { return initialized; }

	bool CheckButtonsPressed(int stateToCheck);

	bool TrianglePressed();
	bool CirclePressed();
	bool XPressed();
	bool SquarePressed();
	bool L1Pressed();
	bool L2Pressed();
	bool R1Pressed();
	bool R2Pressed();
	bool L3Pressed();
	bool R3Pressed();
	bool OptionsPressed();
	bool DpadUpPressed();
	bool DpadRightPressed();
	bool DpadDownPressed();
	bool DpadLeftPressed();
	bool TouchpadPressed();

	// Sticks analogicos crudos (0-255, 128 = centro). Sin confirmar en hardware real.
	uint8_t LeftStickX();
	uint8_t LeftStickY();
	uint8_t RightStickX();
	uint8_t RightStickY();
};

#endif
