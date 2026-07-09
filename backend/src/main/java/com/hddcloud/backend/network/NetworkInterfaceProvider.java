package com.hddcloud.backend.network;

import java.util.List;

/**
 * Supplies the set of network interfaces to inspect. Abstracted so tests can substitute
 * fake interfaces instead of real OS network hardware.
 */
public interface NetworkInterfaceProvider {

    List<NetworkInterfaceSnapshot> listInterfaces();
}
