package com.hddcloud.backend.web;

public record StatusResponse(
        String storage,
        String rootLabel,
        Long freeSpaceBytes,
        Long totalSpaceBytes) {

    public static StatusResponse online(String rootLabel, long freeSpaceBytes, long totalSpaceBytes) {
        return new StatusResponse("ONLINE", rootLabel, freeSpaceBytes, totalSpaceBytes);
    }

    public static StatusResponse offline() {
        return new StatusResponse("OFFLINE", null, null, null);
    }
}
