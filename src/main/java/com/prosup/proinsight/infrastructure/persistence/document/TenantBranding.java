package com.prosup.proinsight.infrastructure.persistence.document;

public class TenantBranding {

    private String logoUrl;
    private String primaryColor;
    private String website;

    public TenantBranding() {
    }

    public TenantBranding(String logoUrl, String primaryColor, String website) {
        this.logoUrl = logoUrl;
        this.primaryColor = primaryColor;
        this.website = website;
    }

    public String getLogoUrl() {
        return logoUrl;
    }

    public void setLogoUrl(String logoUrl) {
        this.logoUrl = logoUrl;
    }

    public String getPrimaryColor() {
        return primaryColor;
    }

    public void setPrimaryColor(String primaryColor) {
        this.primaryColor = primaryColor;
    }

    public String getWebsite() {
        return website;
    }

    public void setWebsite(String website) {
        this.website = website;
    }
}
