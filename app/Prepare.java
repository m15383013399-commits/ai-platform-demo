import com.aiplatform.ontology.service.DsCrypto;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.neo4j.driver.*;
import java.nio.file.*;
import java.sql.DriverManager;
import java.util.*;
public class Prepare {
    static String env(String k) {return Objects.requireNonNull(System.getenv(k), k);}
    public static void main(String[] args) throws Exception {
        var graphLines=Files.readAllLines(Path.of("/seed/graph.cypher"));
        String pw=env("MYSQL_PASSWORD");
        try (var c=DriverManager.getConnection(env("SPRING_DATASOURCE_URL"),"root",pw)) {
            c.setAutoCommit(false);
            var b=new BCryptPasswordEncoder();
            try (var u=c.prepareStatement("UPDATE sys_user SET password=?, updated_at=updated_at WHERE username=? AND password='@NEW_DEMO_ACCOUNT@'");
                 var s=c.createStatement(); var rs=s.executeQuery("SELECT username FROM sys_user WHERE password='@NEW_DEMO_ACCOUNT@'")) {
                while(rs.next()){
                    String user=rs.getString(1);
                    u.setString(1,b.encode(user.equals("admin")?env("DEMO_LOGIN"):UUID.randomUUID().toString()));
                    u.setString(2,user);u.executeUpdate();
                }
            }
            try(var u=c.prepareStatement("UPDATE ont_datasource SET password_enc=?, updated_at=updated_at WHERE code='contract-db' AND password_enc='@NEW_DEMO_DB@'")){
                u.setString(1,new DsCrypto(env("ONT_SYNC_SECRET")).encrypt(pw)); u.executeUpdate();
            }
            c.commit();
        }
        Path marker=Path.of("/state/graph.ready");
        if(!Files.exists(marker)){
            try(var driver=GraphDatabase.driver("bolt://graph:7687",AuthTokens.basic("neo4j",env("NEO4J_PASSWORD")));var session=driver.session()){
                session.executeWrite(tx->{
                    if(tx.run("MATCH (n) RETURN count(n)").single().get(0).asLong()!=0) return null;
                    for(String line:graphLines) {
                        if(!line.isBlank()) tx.run(line.strip().replaceFirst(";$","")).consume();
                    }
                    long n=tx.run("MATCH (n:OntInstance) RETURN count(n)").single().get(0).asLong();
                    long e=tx.run("MATCH ()-[r:ONT_EDGE]->() RETURN count(r)").single().get(0).asLong();
                    if(n!=30||e!=28) throw new IllegalStateException("Graph import verification failed");
                    System.out.println("Graph restored: "+n+" nodes, "+e+" edges");
                    return null;
                });
            }
            Files.writeString(marker,"ok");
        }
        System.out.println("Demo data ready.");
    }
}
