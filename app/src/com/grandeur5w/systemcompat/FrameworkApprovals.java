package com.grandeur5w.systemcompat;

/** Exact original pair and the one revised MODE-system candidate; superseded pins are excluded. */
public final class FrameworkApprovals {
    private FrameworkApprovals() {}
    public static final FrameworkStateVerifier.Manifest MANIFEST=new FrameworkStateVerifier.Manifest(
        new FrameworkStateVerifier.Entry[]{
            new FrameworkStateVerifier.Entry("/system/framework/automotive.odex","32613b5d0639fdf6a85c18574c2bb3b8d8cc7b02fcaeb5e1d9291e65416181b3",5340272L),
            new FrameworkStateVerifier.Entry("/system/framework/com.hkmc.ext.hcan.odex","bb1159ff1f4e7fd19c2bc14332b644fc0ae64988e8f199a88273cbc727528329",219312L),
            new FrameworkStateVerifier.Entry("/system/framework/com.infobank.odex","a209a9c6df34c78ff6d02c9cbf4eabeba1a9b706f01b23eb0c3e03d44d4b5728",3408152L),
            new FrameworkStateVerifier.Entry("/system/framework/framework2.odex","15b403048e79ca02374ec25070ba1282446fca21399ec0e14529a4f36091e6c8",1921072L),
            new FrameworkStateVerifier.Entry("/system/bin/hscand","04ad3867bfc4a7382c5c5fb5430916bcaa1646ab5cb78eacfdef6a3c72116f0f",13584L)
        },
        new FrameworkStateVerifier.Entry("/system/framework/automotive-service.jar","37ed66df60f58a2601aafc8205417d8409c5cd9d4fb2d78f80fd7a8892660279",313L),
        new FrameworkStateVerifier.Entry("/system/framework/automotive-service.odex","8c00e2a7f49b6b392c89aae6b7e7be8f4dc70959cc58ea1399385032955d2ae5",4944224L)
    );
}
