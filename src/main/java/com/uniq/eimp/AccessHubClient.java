package com.uniq.eimp;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
@Service
public class AccessHubClient {
 public record Identity(long id,String username,String name,String email,String role) {}
 private final ObjectMapper json;
 private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
 public AccessHubClient(ObjectMapper json){this.json=json;}
 private ResponseStatusException unavailable(){return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"AccessHub unavailable");}
 private JsonNode call(String path,Map<String,?> body){
  String key=System.getenv("EIMP_INTEGRATION_KEY"),url=System.getenv("ACCESSHUB_URL");
  if(key==null||key.length()<32||!"https://accesshub-povv.onrender.com".equals(url))throw unavailable();
  try{
   var request=HttpRequest.newBuilder(URI.create(url+path)).timeout(Duration.ofSeconds(45)).header("Authorization","Bearer "+key).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
   var response=http.send(request,HttpResponse.BodyHandlers.ofString());
   if(response.statusCode()==429)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
   if(response.statusCode()!=200)throw unavailable();
   return json.readTree(response.body());
  }catch(InterruptedException e){Thread.currentThread().interrupt();throw unavailable();}
  catch(java.io.IOException|IllegalArgumentException e){throw unavailable();}
 }
 public Identity login(String login,String password,String role){
  if(!java.util.Set.of("CUSTOMER","UNDERWRITER").contains(role)||login==null||login.isBlank()||login.length()>254||password==null||password.isEmpty()||password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  String canonical="CUSTOMER".equals(role)?login.toLowerCase(java.util.Locale.ROOT):login;
  var r=call("/internal/auth/EIMP",Map.of("login",canonical,"password",password,"role_code",role));
  if(r==null||!r.path("authenticated").isBoolean()||!r.path("allowed").isBoolean())throw unavailable();
  if(!r.path("authenticated").booleanValue()||!r.path("allowed").booleanValue())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  var id=r.path("user_id");var username=r.path("username");var name=r.path("full_name");var email=r.path("email");
  if(!id.isIntegralNumber()||!id.canConvertToLong()||id.longValue()<=0||!username.isTextual()||!name.isTextual()||!email.isTextual()||!canonical.equals("CUSTOMER".equals(role)?email.textValue():username.textValue()))throw unavailable();
  return new Identity(id.longValue(),username.textValue(),name.textValue(),email.textValue(),role);
 }
 public boolean allowed(Identity i){
  var r=call("/internal/access/EIMP",Map.of("username",i.username(),"user_id",i.id(),"role_code",i.role()));
  if(r==null||!r.path("allowed").isBoolean())throw unavailable();
  return r.path("allowed").booleanValue();
 }
}
