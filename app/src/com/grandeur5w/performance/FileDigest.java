package com.grandeur5w.performance;

import java.io.*;
import java.security.MessageDigest;

final class FileDigest {

  static String hash(File file) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    FileInputStream in = new FileInputStream(file);
    try {
      byte[] buffer = new byte[32768];
      int n;
      while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
    } finally {
      in.close();
    }
    StringBuilder out = new StringBuilder();
    for (byte b : digest.digest()) {
      if ((b & 255) < 16) out.append('0');
      out.append(Integer.toHexString(b & 255));
    }
    return out.toString();
  }
}
