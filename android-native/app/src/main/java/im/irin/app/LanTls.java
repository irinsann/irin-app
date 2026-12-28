package im.irin.app;

import javax.net.ssl.*;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import okhttp3.tls.*;
import static im.irin.app.LanWire.*;

final class LanTls {
 final HeldCertificate self;
 final String id;
 final HandshakeCertificates credentials;
 LanTls()throws Exception{
  self=new HeldCertificate.Builder().commonName("Irin LocalSend").ecdsa256().build();
  id=fingerprint(self.certificate());
  credentials=new HandshakeCertificates.Builder().heldCertificate(self).build();
 }
 // Scoped to the selected LocalSend endpoint only. No system or Irin HTTP defaults are changed.
 static final class PeerTrust implements X509TrustManager {
  final String pin;
  PeerTrust(String value){pin=value;}
  public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
  public void checkClientTrusted(X509Certificate[] chain,String auth)throws CertificateException{
   throw new CertificateException("Client authentication not supported");
  }
  public void checkServerTrusted(X509Certificate[] chain,String auth)throws CertificateException{
   try{
    if(chain.length==0||!pin.equalsIgnoreCase(fingerprint(chain[0])))throw new CertificateException("设备指纹已变化");
    chain[0].checkValidity();
   }catch(Exception e){throw new CertificateException(e);}
  }
 }
 OkHttpClient client(String host,String pin)throws Exception{
  PeerTrust trust=new PeerTrust(pin);
  SSLContext context=SSLContext.getInstance("TLS");
  context.init(new KeyManager[]{credentials.keyManager()},new TrustManager[]{trust},new SecureRandom());
  return new OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
   .sslSocketFactory(context.getSocketFactory(),trust)
   .hostnameVerifier((name,session)->{
    try{return host.equals(name)&&pin.equalsIgnoreCase(fingerprint(session.getPeerCertificates()[0]));}
    catch(Exception e){return false;}
   }).connectTimeout(6,TimeUnit.SECONDS).readTimeout(100,TimeUnit.SECONDS)
   .writeTimeout(40,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false)
   .retryOnConnectionFailure(false).build();
 }
}
