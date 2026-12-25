package com.samp.mobile.launcher.util;

import android.util.Log;

import com.samp.mobile.launcher.config.Config;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.Random;

/**
 * Clean SA-MP UDP Query API client (ping 'p' and server info 'i').
 */
public final class SampQueryAPI implements Closeable {

    private static final Charset CP1251 = Charset.forName("windows-1251");
    private static final int SOCKET_TIMEOUT_MS = 2000;
    private static final int MAX_PACKET_SIZE = 3072;
    private static final int HEADER_SIZE = 11;

    private final int mPort;
    private final Random mRandom = new Random();
    private InetAddress mAddress;
    private String mHostIp = "";
    private DatagramSocket mSocket;
    private boolean mReady = true;

    public SampQueryAPI(String host, int port) {
        mPort = port;
        try {
            mAddress = InetAddress.getByName(host);
            mHostIp = mAddress.getHostAddress();
        } catch (UnknownHostException e) {
            Log.w(Config.TAG, "SampQueryAPI: failed to resolve host " + host, e);
            mReady = false;
        }
        if (mReady) {
            try {
                mSocket = new DatagramSocket();
                mSocket.setSoTimeout(SOCKET_TIMEOUT_MS);
            } catch (SocketException e) {
                Log.w(Config.TAG, "SampQueryAPI: failed to open UDP socket", e);
                mReady = false;
            }
        }
    }

    public boolean isReady() {
        return mReady && mSocket != null && !mSocket.isClosed() && mAddress != null;
    }

    public boolean ping() {
        if (!isReady()) {
            return false;
        }
        byte[] payload = new byte[4];
        mRandom.nextBytes(payload);
        payload[0] = (byte) (((payload[0] & 0xFF) % 100) + 110);
        payload[1] = (byte) (payload[1] & 0x7F);
        payload[2] = (byte) (payload[2] & 0x7F);
        payload[3] = (byte) ((payload[3] & 0xFF) % 50);

        byte[] reply = sendAndReceive('p', payload);
        if (reply == null || reply.length < HEADER_SIZE + 4) {
            return false;
        }
        return reply[10] == 'p'
                && reply[11] == payload[0]
                && reply[12] == payload[1]
                && reply[13] == payload[2]
                && reply[14] == payload[3];
    }

    /**
     * Queries server info packet ('i').
     * Returns [passwordFlag, players, maxPlayers, hostname, gamemode, language] or null on failure.
     */
    public String[] queryInfo() {
        if (!isReady()) {
            return null;
        }
        byte[] reply = sendAndReceive('i', null);
        if (reply == null || reply.length < HEADER_SIZE + 5) {
            return null;
        }
        try {
            ByteBuffer buf = ByteBuffer.wrap(reply).order(ByteOrder.LITTLE_ENDIAN);
            buf.position(HEADER_SIZE);
            String[] result = new String[6];
            result[0] = buf.get() == 0 ? "0" : "1";
            result[1] = String.valueOf(buf.getShort() & 0xFFFF);
            result[2] = String.valueOf(buf.getShort() & 0xFFFF);
            result[3] = readLengthPrefixedString(buf);
            result[4] = readLengthPrefixedString(buf);
            result[5] = readLengthPrefixedString(buf);
            return result;
        } catch (BufferUnderflowException | IllegalArgumentException e) {
            Log.w(Config.TAG, "SampQueryAPI: malformed info response from " + mHostIp + ":" + mPort, e);
            return null;
        }
    }

    private byte[] sendAndReceive(char opcode, byte[] extra) {
        DatagramPacket packet = buildPacket(opcode, extra);
        if (packet == null) {
            return null;
        }
        try {
            mSocket.send(packet);
            byte[] buffer = new byte[MAX_PACKET_SIZE];
            DatagramPacket response = new DatagramPacket(buffer, buffer.length);
            mSocket.receive(response);
            int len = response.getLength();
            if (len <= 0) {
                return null;
            }
            byte[] out = new byte[len];
            System.arraycopy(response.getData(), response.getOffset(), out, 0, len);
            return out;
        } catch (IOException e) {
            return null;
        }
    }

    private DatagramPacket buildPacket(char opcode, byte[] extra) {
        if (mAddress == null) {
            return null;
        }
        String[] octets = mHostIp.split("\\.");
        if (octets.length != 4) {
            return null;
        }
        try {
            int extraLen = extra != null ? extra.length : 0;
            byte[] data = new byte[HEADER_SIZE + extraLen];
            data[0] = 'S';
            data[1] = 'A';
            data[2] = 'M';
            data[3] = 'P';
            for (int i = 0; i < 4; i++) {
                data[4 + i] = (byte) (Integer.parseInt(octets[i]) & 0xFF);
            }
            data[8] = (byte) (mPort & 0xFF);
            data[9] = (byte) ((mPort >> 8) & 0xFF);
            data[10] = (byte) opcode;
            if (extraLen > 0) {
                System.arraycopy(extra, 0, data, HEADER_SIZE, extraLen);
            }
            return new DatagramPacket(data, data.length, mAddress, mPort);
        } catch (NumberFormatException e) {
            Log.w(Config.TAG, "SampQueryAPI: invalid IPv4 address " + mHostIp, e);
            return null;
        }
    }

    private static String readLengthPrefixedString(ByteBuffer buf) {
        int len = buf.getInt();
        if (len < 0 || len > buf.remaining()) {
            throw new BufferUnderflowException();
        }
        byte[] bytes = new byte[len];
        buf.get(bytes);
        return new String(bytes, CP1251);
    }

    @Override
    public void close() {
        if (mSocket != null && !mSocket.isClosed()) {
            mSocket.close();
        }
    }
}
