package com.dualcam.v3;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.util.Arrays;

/** Sony PTP/IP. Use from one thread only. */
class Ptp {
  private Socket cmd, evt;
  private DataInputStream in;
  private OutputStream out;
  private int tid = 0;

  static ByteBuffer buf(int n) { return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN); }

  private static void send(OutputStream o, int type, byte[] p) throws IOException {
    o.write(buf(8 + p.length).putInt(8 + p.length).putInt(type).put(p).array());
    o.flush();
  }
  private static ByteBuffer recv(DataInputStream i) throws IOException {
    int len = Integer.reverseBytes(i.readInt());
    if (len < 8 || len > 16_000_000) throw new IOException("Paquete inválido");
    byte[] b = new byte[len - 4];
    i.readFully(b);
    return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
  }

  private static Socket open(String ip) throws IOException {
    Socket s = new Socket();
    s.connect(new InetSocketAddress(ip, 15740), 4000);
    s.setSoTimeout(8000);
    return s;
  }

  void connect(String ip) throws IOException {
    cmd = open(ip);
    in = new DataInputStream(new BufferedInputStream(cmd.getInputStream()));
    out = cmd.getOutputStream();
    byte[] name = "DualCam\0".getBytes("UTF-16LE");
    byte[] guid = "DualCamMonitor03".getBytes("US-ASCII");
    send(out, 1, buf(20 + name.length).put(guid).put(name).putInt(0x00010000).array());
    ByteBuffer ack = recv(in);
    if (ack.getInt() != 2) throw new IOException("La cámara rechazó la conexión");
    int number = ack.getInt();
    evt = open(ip);
    send(evt.getOutputStream(), 3, buf(4).putInt(number).array());
    if (recv(new DataInputStream(evt.getInputStream())).getInt() != 4) throw new IOException("Canal de eventos rechazado");
    op(0x1002, null, 1);
    op(0x9201, null, 1, 0, 0);
    op(0x9201, null, 2, 0, 0);
    op(0x9202, null, 0x012C);
    op(0x9201, null, 3, 0, 0);
  }

  byte[] op(int code, byte[] data, int... params) throws IOException {
    int id = tid++;
    ByteBuffer r = buf(10 + 4 * params.length).putInt(data == null ? 1 : 2).putShort((short) code).putInt(id);
    for (int p : params) r.putInt(p);
    send(out, 6, r.array());
    if (data != null) {
      send(out, 9, buf(12).putInt(id).putLong(data.length).array());
      send(out, 12, buf(4 + data.length).putInt(id).put(data).array());
    }
    ByteArrayOutputStream got = new ByteArrayOutputStream();
    while (true) {
      ByteBuffer b = recv(in);
      int type = b.getInt();
      if (type == 10 || type == 12) { b.getInt(); got.write(b.array(), b.position(), b.remaining()); }
      else if (type == 7) {
        int rc = b.getShort() & 0xFFFF;
        if (rc != 0x2001 && rc != 0x201E) throw new PtpError(String.format("op %04X error %04X", code, rc));
        return got.toByteArray();
      }
    }
  }
  static class PtpError extends IOException { PtpError(String m) { super(m); } }

  void control(int prop, byte[] v) throws IOException { op(0x9207, v, prop); }
  void step(int prop, int dir) throws IOException { control(prop, new byte[]{(byte) dir}); }
  void set32(int prop, int v) throws IOException { op(0x9205, buf(4).putInt(v).array(), prop); }
  void button(int prop) throws IOException {
    control(prop, new byte[]{2, 0});
    control(prop, new byte[]{1, 0});
  }

  byte[] liveView() throws IOException {
    byte[] d = op(0x1009, null, 0xFFFFC002);
    if (d.length < 8) return null;
    ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
    int off = b.getInt(), len = b.getInt();
    return off >= 0 && len > 0 && off + len <= d.length ? Arrays.copyOfRange(d, off, off + len) : null;
  }

  /** Current value of a property: finds code+type in the dataset. -1 if absent. */
  static long prop(byte[] d, int code, int type) {
    int size = type <= 2 ? 1 : type <= 4 ? 2 : 4;
    ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
    for (int i = 8; i + 6 + 2 * size <= d.length; i++) {
      if ((b.getShort(i) & 0xFFFF) != code || b.getShort(i + 2) != type || d[i + 4] > 2 || d[i + 5] > 2) continue;
      int at = i + 6 + size;
      return size == 1 ? d[at] & 0xFF : size == 2 ? b.getShort(at) & 0xFFFF : b.getInt(at) & 0xFFFFFFFFL;
    }
    return -1;
  }

  void close() {
    try { if (cmd != null) cmd.close(); if (evt != null) evt.close(); } catch (IOException ignored) {}
  }
}
