package org.librehu.core.mcu

/** The MCU of the reference head unit (Jancar UJC201, AC8257), used by most tests. */
internal val JAC: McuProtocol = McuProfiles.protocolFor(McuProfiles.builtIn("jancar-jac-v1"))
internal val JAC_BOARD: BoardSpec = McuProfiles.builtIn("jancar-jac-v1").board
