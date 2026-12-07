package com.user.management.model;

public class Student {
    
    private String name;
    private long mobile;
    private String email;
    
    public Student() {
    }

    public Student(String name, long mobile, String email) {
        this.name = name;
        this.mobile = mobile;
        this.email = email;
    }
    
    //getter and setters

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public long getMobile() {
        return mobile;
    }

    public void setMobile(long mobile) {
        this.mobile = mobile;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String toString() {
        return "Student [name=" + name + ", mobile=" + mobile + ", email=" + email + "]";
    }
}
