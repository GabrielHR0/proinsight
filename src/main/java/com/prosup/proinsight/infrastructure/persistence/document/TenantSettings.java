package com.prosup.proinsight.infrastructure.persistence.document;

public class TenantSettings {

    private boolean allowStaffSharing = true;
    private boolean allowStaffCreateProtocols = false;

    public TenantSettings() {
    }

    public TenantSettings(boolean allowStaffSharing, boolean allowStaffCreateProtocols) {
        this.allowStaffSharing = allowStaffSharing;
        this.allowStaffCreateProtocols = allowStaffCreateProtocols;
    }

    public boolean isAllowStaffSharing() {
        return allowStaffSharing;
    }

    public void setAllowStaffSharing(boolean allowStaffSharing) {
        this.allowStaffSharing = allowStaffSharing;
    }

    public boolean isAllowStaffCreateProtocols() {
        return allowStaffCreateProtocols;
    }

    public void setAllowStaffCreateProtocols(boolean allowStaffCreateProtocols) {
        this.allowStaffCreateProtocols = allowStaffCreateProtocols;
    }
}
