// Adaptado de samples/input/input/controller.cpp (OpenOrbis-PS4-Toolchain).
// Simplificado: sin flancos prev/actual (ver limitacion documentada en docs/RESULTADOS.md).
#include "controller.h"
#include "../common/log.h"

Controller::Controller() {}
Controller::~Controller() {}

bool Controller::Init(int controllerUserID)
{
    if (scePadInit() != 0)
    {
        DEBUGLOG << "[ERROR] Fallo al inicializar scePadInit().";
        return false;
    }

    if (controllerUserID < 0)
    {
        OrbisUserServiceInitializeParams param;
        param.priority = ORBIS_KERNEL_PRIO_FIFO_LOWEST;
        sceUserServiceInitialize(&param);
        sceUserServiceGetInitialUser(&this->userID);
    }
    else
    {
        this->userID = controllerUserID;
    }

    this->pad = scePadOpen(this->userID, 0, 0, NULL);

    if (this->pad < 0)
    {
        DEBUGLOG << "[ERROR] scePadOpen() fallo, handle=" << this->pad;
        return false;
    }

    initialized = true;
    return true;
}

void Controller::setButtonState(int state)
{
    this->buttonState = state;
}

bool Controller::CheckButtonsPressed(int stateToCheck)
{
    OrbisPadData data;
    scePadReadState(this->pad, &data);
    setButtonState(data.buttons);
    return (this->buttonState & stateToCheck) != 0;
}

bool Controller::TrianglePressed() { return CheckButtonsPressed(ORBIS_PAD_BUTTON_TRIANGLE); }
bool Controller::CirclePressed()   { return CheckButtonsPressed(ORBIS_PAD_BUTTON_CIRCLE); }
bool Controller::XPressed()        { return CheckButtonsPressed(ORBIS_PAD_BUTTON_CROSS); }
bool Controller::SquarePressed()   { return CheckButtonsPressed(ORBIS_PAD_BUTTON_SQUARE); }
bool Controller::L1Pressed()       { return CheckButtonsPressed(ORBIS_PAD_BUTTON_L1); }
bool Controller::L2Pressed()       { return CheckButtonsPressed(ORBIS_PAD_BUTTON_L2); }
bool Controller::R1Pressed()       { return CheckButtonsPressed(ORBIS_PAD_BUTTON_R1); }
bool Controller::R2Pressed()       { return CheckButtonsPressed(ORBIS_PAD_BUTTON_R2); }
bool Controller::L3Pressed()       { return CheckButtonsPressed(ORBIS_PAD_BUTTON_L3); }
bool Controller::R3Pressed()       { return CheckButtonsPressed(ORBIS_PAD_BUTTON_R3); }
bool Controller::OptionsPressed()  { return CheckButtonsPressed(ORBIS_PAD_BUTTON_OPTIONS); }
bool Controller::DpadUpPressed()   { return CheckButtonsPressed(ORBIS_PAD_BUTTON_UP); }
bool Controller::DpadRightPressed(){ return CheckButtonsPressed(ORBIS_PAD_BUTTON_RIGHT); }
bool Controller::DpadDownPressed() { return CheckButtonsPressed(ORBIS_PAD_BUTTON_DOWN); }
bool Controller::DpadLeftPressed() { return CheckButtonsPressed(ORBIS_PAD_BUTTON_LEFT); }
bool Controller::TouchpadPressed() { return CheckButtonsPressed(ORBIS_PAD_BUTTON_TOUCH_PAD); }

uint8_t Controller::LeftStickX()  { OrbisPadData d; scePadReadState(pad, &d); return d.leftStick.x; }
uint8_t Controller::LeftStickY()  { OrbisPadData d; scePadReadState(pad, &d); return d.leftStick.y; }
uint8_t Controller::RightStickX() { OrbisPadData d; scePadReadState(pad, &d); return d.rightStick.x; }
uint8_t Controller::RightStickY() { OrbisPadData d; scePadReadState(pad, &d); return d.rightStick.y; }
