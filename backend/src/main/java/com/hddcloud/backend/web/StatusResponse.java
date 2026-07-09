package com.hddcloud.backend.web;

import java.util.List;

public record StatusResponse(
        String storage,
        String network,
        List<String> hostAddresses,
        String rootLabel,
        Long freeSpaceBytes,
        Long totalSpaceBytes) {

    public static StatusResponse online(
            String rootLabel, long freeSpaceBytes, long totalSpaceBytes, String network, List<String> hostAddresses) {
        return new StatusResponse("ONLINE", network, hostAddresses, rootLabel, freeSpaceBytes, totalSpaceBytes);
    }

    public static StatusResponse offline(String network, List<String> hostAddresses) {
        return new StatusResponse("OFFLINE", network, hostAddresses, null, null, null);
    }
}
