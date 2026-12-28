package com.ipscan.movil;

/** Prefijos de los fabricantes mas habituales, por los primeros bytes de la MAC. */
class Vendors {

    private static final String[][] TABLE = {
            {"001A11", "Google"}, {"0022B0", "Google"},
            {"3C5AB4", "Google"}, {"F4F5D8", "Google"}, {"6C7CFD", "Google"},
            {"D850E6", "Xiaomi"}, {"64CC2E", "Xiaomi"}, {"F0B429", "Xiaomi"},
            {"7811DC", "Xiaomi"}, {"28E31F", "Xiaomi"},
            {"E0B9BA", "Apple"}, {"F0DBE2", "Apple"}, {"A4C361", "Apple"},
            {"3C22FB", "Apple"}, {"F0DBF8", "Apple"}, {"6C4008", "Apple"},
            {"001DD3", "Samsung"}, {"5001BB", "Samsung"}, {"B8D9CE", "Samsung"},
            {"C4500C", "Samsung"}, {"78BDBC", "Samsung"},
            {"0025B3", "Huawei"}, {"D0577B", "Huawei"}, {"54A51B", "Huawei"},
            {"F4C714", "Huawei"}, {"88E3AB", "Huawei"},
            {"001349", "TP-Link"}, {"34E894", "TP-Link"}, {"A42BB0", "TP-Link"},
            {"D8479D", "TP-Link"}, {"780B98", "TP-Link"},
            {"000C42", "Routerboard"}, {"744D28", "Routerboard"},
            {"2CC81B", "Routerboard"}, {"6C3B6B", "Routerboard"},
            {"001EA6", "AVM (Fritz)"}, {"34D1CE", "AVM (Fritz)"},
            {"E0B3EE", "AVM (Fritz)"}, {"5C4957", "AVM (Fritz)"},
            {"001DD8", "Microsoft"}, {"0017FA", "Microsoft"}, {"7C1E52", "Microsoft"},
            {"000D3A", "Microsoft"}, {"281878", "Microsoft"}, {"C83F26", "Microsoft"},
            {"001CC4", "HP"}, {"001A4B", "HP"}, {"3CD92B", "HP"}, {"B4B52F", "HP"},
            {"002248", "Dell"}, {"0060B6", "Dell"}, {"F8B156", "Dell"},
            {"0C8268", "Dell"}, {"149372", "Dell"},
            {"001E37", "Lenovo"}, {"6C0B84", "Lenovo"}, {"0021CC", "Lenovo"},
            {"7C8BCA", "Lenovo"}, {"00259C", "Cisco-Linksys"},
            {"001795", "Cisco"}, {"00408C", "Cisco"},
            {"00A0F8", "Zebra"}, {"001B17", "Palo Alto"},
            {"00005E", "ICANN"}, {"0024E4", "Withings"},
            {"00E04C", "Realtek"}, {"002354", "Asus"}, {"1C872C", "Asus"},
            {"AC220B", "Asus"}, {"2C56DC", "Asus"}, {"0026F2", "Netgear"},
            {"A00460", "Netgear"}, {"44944A", "Netgear"}, {"9C3DCF", "Netgear"},
            {"0025D3", "Apple"}, {"B8F6B1", "Intel"}, {"0024D7", "Intel"},
            {"A0A8CD", "Intel"}, {"001E64", "Intel"}, {"E4A471", "Intel"},
            {"001E58", "D-Link"}, {"1CBDB9", "D-Link"}, {"F07D68", "D-Link"},
            {"000D93", "Apple"}, {"00265A", "Ubiquiti"}, {"24A43C", "Ubiquiti"},
            {"B4FBE4", "Ubiquiti"}, {"F09FC2", "Ubiquiti"}, {"0027E9", "Raspberry Pi"},
            {"B827EB", "Raspberry Pi"}, {"DCA632", "Raspberry Pi"},
            {"E45F01", "Raspberry Pi"}, {"2CCF67", "Raspberry Pi"},
            {"00089B", "ICP Electronics"}, {"0026CA", "Cisco"},
            {"6C5AB0", "Tenda"}, {"C83A35", "Tenda"}, {"002369", "Tenda"},
            {"001841", "Hon Hai"}, {"F0DEF1", "Wistron"},
            {"0024D1", "Sonos"}, {"949F3E", "Sonos"}, {"7828CA", "Sonos"},
            {"000C29", "VMware"}, {"00155D", "Microsoft Hyper-V"},
            {"525400", "QEMU/KVM"}, {"080027", "VirtualBox"},
    };

    /** Devuelve el fabricante, o cadena vacia si el prefijo no esta en la tabla. */
    static String name(String mac) {
        if (mac == null || mac.length() < 8) return "";
        String prefix = mac.replace(":", "").replace("-", "")
                .toUpperCase(java.util.Locale.ROOT);
        for (String[] row : TABLE) {
            if (prefix.startsWith(row[0])) return row[1];
        }
        return "";
    }
}
