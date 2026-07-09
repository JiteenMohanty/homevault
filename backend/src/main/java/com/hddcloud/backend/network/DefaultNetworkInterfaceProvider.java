package com.hddcloud.backend.network;

import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class DefaultNetworkInterfaceProvider implements NetworkInterfaceProvider {

    private static final Logger log = LoggerFactory.getLogger(DefaultNetworkInterfaceProvider.class);

    @Override
    public List<NetworkInterfaceSnapshot> listInterfaces() {
        List<NetworkInterfaceSnapshot> result = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                try {
                    result.add(new NetworkInterfaceSnapshot(
                            ni.isUp(), ni.isLoopback(), ni.isVirtual(), Collections.list(ni.getInetAddresses())));
                } catch (SocketException e) {
                    log.info("Could not inspect network interface {}: {}", ni.getName(), e.getMessage());
                }
            }
        } catch (SocketException e) {
            log.info("Could not enumerate network interfaces: {}", e.getMessage());
        }
        return result;
    }
}
