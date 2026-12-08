package com.prosup.proinsight.infrastructure.persistence.document;

import com.prosup.proinsight.domain.model.Endereco;

public class TenantContact {

    private String email;
    private String phone;
    private Endereco address;

    public TenantContact() {
    }

    public TenantContact(String email, String phone, Endereco address) {
        this.email = email;
        this.phone = phone;
        this.address = address;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public Endereco getAddress() {
        return address;
    }

    public void setAddress(Endereco address) {
        this.address = address;
    }
}
