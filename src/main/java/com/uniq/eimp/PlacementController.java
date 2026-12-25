package com.uniq.eimp;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/placement")
public class PlacementController {
 @Value("${PLACEMENT_SUPPORT_KEY:}") private String key;
 @Value("${eimp.claims.jdbc-url:}") private String url;
 @Value("${eimp.claims.jdbc-user:}") private String user;
 @Value("${eimp.claims.jdbc-password:}") private String password;
 private int failures;
 private long blockedUntil;
 private synchronized void authorize(String supplied,HttpServletResponse response){
  response.setHeader("Cache-Control","no-store");
  if(key==null||key.length()<24) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Placement key not configured");
  if(System.currentTimeMillis()<blockedUntil) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
  if(supplied==null||supplied.length()>256||!MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8))){
   if(++failures>=10){blockedUntil=System.currentTimeMillis()+60000;failures=0;}
   throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  }
  failures=0;
 }
 private Connection connect() throws SQLException {
  if(url==null||url.isBlank()) throw new SQLException("Database not configured");
  return DriverManager.getConnection(url,user,password);
 }
 private static final String TABLE="uniq_placement.placement_record";
 private static final String COLS="placement_month,student_name,degree,graduation_year,interviews_attended,placed_company,previous_ctc,offered_ctc,placement_type,offer_date,joining_date,offer_status,designation,work_location,notes,training_batch,placement_branch";
 private static final Set<String> DATES=Set.of("placement_month","offer_date","joining_date","training_batch");
 private static final Set<String> PLACEMENT_BRANCHES=Set.of("Trichy","Chennai","Madurai");
 private static final Set<String> NEW_FIELDS=Set.of("training_batch","placement_branch");
 private static final Set<String> INTS=Set.of("graduation_year","interviews_attended");
 private static final Set<String> NUMS=Set.of("previous_ctc","offered_ctc");
 @GetMapping("/records")
 public List<Map<String,Object>> records(@RequestHeader(value="X-Placement-Key",required=false) String supplied,HttpServletResponse response){
  authorize(supplied,response);
  try(var c=connect();var s=c.prepareStatement("select id,"+COLS+" from "+TABLE+" order by placement_month desc nulls last,source_row nulls last,created_at desc");var rs=s.executeQuery()){
   var out=new ArrayList<Map<String,Object>>();
   while(rs.next()){var row=new LinkedHashMap<String,Object>();for(int i=1;i<=rs.getMetaData().getColumnCount();i++)row.put(rs.getMetaData().getColumnLabel(i),rs.getString(i));out.add(row);}
   return out;
  }catch(SQLException ex){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Placement database unavailable");}
 }
 @PostMapping("/records")
 @ResponseStatus(HttpStatus.CREATED)
 public Map<String,String> add(@RequestHeader(value="X-Placement-Key",required=false) String supplied,@RequestBody Map<String,Object> row,HttpServletResponse response){
  authorize(supplied,response);return save(null,row);
 }
 @PutMapping("/records/{id}")
 public Map<String,String> edit(@RequestHeader(value="X-Placement-Key",required=false) String supplied,@PathVariable UUID id,@RequestBody Map<String,Object> row,HttpServletResponse response){
  authorize(supplied,response);return save(id,row);
 }
 private Map<String,String> save(UUID id,Map<String,Object> row){
  var fields=Arrays.stream(COLS.split(",")).filter(f->id==null||!NEW_FIELDS.contains(f)||row.containsKey(f)).toArray(String[]::new);
  var vals=new ArrayList<Object>();
  try{
   for(String f:fields){
    Object raw=row.get(f);String v=raw==null?"":raw.toString().trim();
    if(v.length()>4000)throw new IllegalArgumentException();
    if(v.isEmpty()){if(f.equals("student_name")||f.equals("offered_ctc"))throw new IllegalArgumentException();vals.add(null);continue;}
    if(DATES.contains(f)){var d=LocalDate.parse(v);if((f.equals("placement_month")||f.equals("training_batch"))&&d.getDayOfMonth()!=1)throw new IllegalArgumentException();vals.add(d);}
    else if(INTS.contains(f)){int n=Integer.parseInt(v);if(n<0||f.equals("graduation_year")&&(n<1900||n>2100))throw new IllegalArgumentException();vals.add(n);}
    else if(NUMS.contains(f)){var n=new BigDecimal(v);if(n.signum()<0||f.equals("offered_ctc")&&n.signum()==0||n.scale()>2||n.precision()>14)throw new IllegalArgumentException();vals.add(n);}
    else {if(f.equals("student_name")&&v.length()>200||f.equals("placement_branch")&&!PLACEMENT_BRANCHES.contains(v))throw new IllegalArgumentException();vals.add(v);}
   }
  }catch(RuntimeException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid placement fields");}
  String sql=id==null?"insert into "+TABLE+"("+COLS+") values ("+String.join(",",Collections.nCopies(fields.length,"?"))+") returning id":"update "+TABLE+" set "+String.join("=?,",fields)+"=?,updated_at=now() where id=? returning id";
  try(var c=connect();var s=c.prepareStatement(sql)){
   for(int i=0;i<vals.size();i++){if(vals.get(i)==null){String f=fields[i];s.setNull(i+1,DATES.contains(f)?Types.DATE:INTS.contains(f)?Types.INTEGER:NUMS.contains(f)?Types.NUMERIC:Types.VARCHAR);}else s.setObject(i+1,vals.get(i));}
   if(id!=null)s.setObject(fields.length+1,id);
   try(var rs=s.executeQuery()){if(!rs.next())throw new ResponseStatusException(HttpStatus.NOT_FOUND);return Map.of("id",rs.getString(1));}
  }catch(SQLException ex){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Unable to save placement record");}
 }
}
