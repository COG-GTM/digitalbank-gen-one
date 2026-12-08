package io.digisic.bank.model.security;

import java.util.Date;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.Temporal;
import javax.persistence.TemporalType;

/**
 * Remember-me token store used by Spring Security's JdbcTokenRepositoryImpl (schema owned by that class).
 * Mapped here so hibernate ddl-auto creates the table on every supported database.
 */
@Entity
@Table(name="persistent_logins")
public class PersistentLogin {

	@Id
	@Column(length=64, nullable=false)
	private String series;

	@Column(length=64, nullable=false)
	private String username;

	@Column(length=64, nullable=false)
	private String token;

	@Temporal(TemporalType.TIMESTAMP)
	@Column(name="last_used", nullable=false)
	private Date lastUsed;
}
