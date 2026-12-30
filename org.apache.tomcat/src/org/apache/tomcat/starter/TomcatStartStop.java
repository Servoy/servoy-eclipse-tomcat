/*
 * Copyright (C) 2014 Servoy BV
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.tomcat.starter;

import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map.Entry;
import java.util.Set;

import org.apache.catalina.Container;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleEvent;
import org.apache.catalina.LifecycleListener;
import org.apache.catalina.Service;
import org.apache.catalina.Wrapper;
import org.apache.catalina.core.StandardContext;
import org.apache.catalina.startup.Catalina;
import org.apache.catalina.webresources.TomcatURLStreamHandlerFactory;
import org.apache.juli.logging.Log;
import org.apache.juli.logging.LogFactory;
import org.apache.tomcat.Activator;
import org.apache.tomcat.OSGIWebappClassLoader;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.apache.tomcat.util.descriptor.web.ServletDef;
import org.apache.tomcat.util.descriptor.web.WebXml;
import org.apache.tomcat.util.descriptor.web.WebXmlParser;
import org.apache.tomcat.websocket.pojo.Constants;
import org.apache.tomcat.websocket.pojo.PojoMethodMapping;
import org.apache.tomcat.websocket.server.DefaultServerEndpointConfigurator;
import org.osgi.framework.Bundle;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.Servlet;
import jakarta.servlet.ServletContext;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.annotation.WebInitParam;
import jakarta.servlet.annotation.WebServlet;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.server.ServerContainer;
import jakarta.websocket.server.ServerEndpoint;
import jakarta.websocket.server.ServerEndpointConfig;
import jakarta.websocket.server.ServerEndpointConfig.Configurator;


/**
 * Actual tomcat starter.
 * @author jcompagner
 */
public class TomcatStartStop
{
	private static final String WEB_FRAGMENT_PATH = "META-INF/web-fragment.xml";

	private static Catalina catalina = null;

	public static void startTomcat(String dir)
	{
		TomcatURLStreamHandlerFactory.disable();
		System.setProperty("catalina.home", dir);
		System.setProperty("catalina.base", dir);

		catalina = new Catalina();
		String file = System.getProperty("webserver-file", null);
		if (file != null) catalina.setConfigFile(dir + "/conf/" + file);
		catalina.setParentClassLoader(new OSGIWebappClassLoader(TomcatStartStop.class.getClassLoader()));
		catalina.load();
		Service[] services = catalina.getServer().findServices();
		for (Service service : services)
		{
			Container[] containers = service.getContainer().findChildren();
			for (Container chost : containers)
			{
				chost.addLifecycleListener(new LifecycleListener()
				{

					@Override
					public void lifecycleEvent(LifecycleEvent event)
					{
						if (event.getType() == Lifecycle.AFTER_START_EVENT)
						{
							try
							{
								Container host = (Container)event.getSource();
								Container[] contexts = host.findChildren();
								for (Container container : contexts)
								{
									StandardContext sc = (StandardContext)container;
									sc.filterStop();
									ServletContext context = sc.getServletContext();
									ServerContainer serverContainer = (ServerContainer)context.getAttribute("jakarta.websocket.server.ServerContainer");
									List<Bundle> fragmentBundles = Collections.emptyList();
									try
									{
										fragmentBundles = Activator.getActivator().getAbsoluteOrderingBundles(context.getContextPath());
									}
									catch (Exception e)
									{
										System.err.println(
											"Tomcat: failed to get web fragment bundles for context '" + context.getContextPath() + "': " + e.getMessage());
									}
									for (Bundle bundle : fragmentBundles)
									{
										registerWebFragment(sc, bundle);
									}
									Set<ServletInstance> servletInstances = Collections.emptySet();
									try
									{
										servletInstances = Activator.getActivator().getServletInstances(context.getContextPath());
									}
									catch (Exception e)
									{
										System.err.println(
											"Tomcat: failed to get servlet instances for context '" + context.getContextPath() + "': " + e.getMessage());
									}
									for (ServletInstance servletInstance : servletInstances)
									{
										try
										{
											Servlet servlet = servletInstance.getServletInstance();
											Wrapper wrapper = sc.createWrapper();
											wrapper.setName(servlet.getClass().getSimpleName());
											wrapper.setServletClass(servlet.getClass().getName());
											wrapper.setServlet(servlet);
											wrapper.setAsyncSupported(true);
											sc.addChild(wrapper);
											wrapper.addMapping(servletInstance.getUrlPattern());
										}
										catch (Exception e)
										{
											e.printStackTrace();
										}
									}

									Set<Class< ? >> annotatedClasses = Collections.emptySet();
									try
									{
										annotatedClasses = Activator.getActivator().getAnnotatedClasses(context.getContextPath());
									}
									catch (Exception e)
									{
										System.err.println(
											"Tomcat: failed to get annotated classes for context '" + context.getContextPath() + "': " + e.getMessage());
									}
									for (Class< ? > cls : annotatedClasses)
									{
										ServerEndpoint serverEndpoint = cls.getAnnotation(ServerEndpoint.class);
										if (serverEndpoint != null)
										{
											try
											{
												String path = serverEndpoint.value();

												// Method mapping
												PojoMethodMapping methodMapping = new PojoMethodMapping(cls, Arrays.asList(serverEndpoint.decoders()), path,
													sc.getInstanceManager());

												// ServerEndpointConfig
												ServerEndpointConfig sec;
												Class< ? extends Configurator> configuratorClazz = serverEndpoint.configurator();
												Configurator configurator = null;
												if (configuratorClazz.equals(Configurator.class))
												{
													configuratorClazz = DefaultServerEndpointConfigurator.class;
												}
												try
												{
													configurator = configuratorClazz.getDeclaredConstructor().newInstance();
												}
												catch (InstantiationException | IllegalAccessException | IllegalArgumentException | InvocationTargetException
													| NoSuchMethodException | SecurityException e)
												{
													throw new DeploymentException("serverContainer.configuratorFail", e);
												}
												sec = ServerEndpointConfig.Builder.create(cls, path).decoders(Arrays.asList(serverEndpoint.decoders()))
													.encoders(
														Arrays.asList(serverEndpoint.encoders()))
													.subprotocols(
														Arrays.asList(serverEndpoint.subprotocols()))
													.configurator(configurator).build();
												sec.getUserProperties().put(Constants.POJO_METHOD_MAPPING_KEY, methodMapping);

												serverContainer.addEndpoint(sec);
											}
											catch (DeploymentException e)
											{
												e.printStackTrace();
											}
										}
										else
										{
											WebFilter webFilter = cls.getAnnotation(WebFilter.class);
											if (webFilter != null)
											{
												String name = webFilter.filterName();
												if (name == null || name.equals("")) name = cls.getName();
												try
												{
													Filter filter = (Filter)cls.getDeclaredConstructor().newInstance();
													FilterDef filterDef = new FilterDef();
													filterDef.setFilterName(name);
													filterDef.setFilter(filter);
													filterDef.setFilterClass(cls.getName());
													for (WebInitParam param : webFilter.initParams())
													{
														filterDef.addInitParameter(param.name(), param.value());
													}
													sc.addFilterDef(filterDef);
													FilterMap map = new FilterMap();
													for (DispatcherType type : webFilter.dispatcherTypes())
													{
														map.setDispatcher(type.name());
													}
													map.setFilterName(name);
													String[] urlPatterns = webFilter.urlPatterns();
													for (String urlPattern : urlPatterns)
													{
														map.addURLPattern(urlPattern);
													}
													sc.addFilterMap(map);
												}
												catch (Exception e)
												{
													e.printStackTrace();
												}

											}
											else
											{
												WebServlet webServlet = cls.getAnnotation(WebServlet.class);
												if (webServlet != null)
												{
													String name = webServlet.name();
													if (name == null || name.equals("")) name = cls.getName();
													try
													{
														Servlet servlet = (Servlet)cls.getDeclaredConstructor().newInstance();
														Wrapper wrapper = sc.createWrapper();
														wrapper.setName(name);
														wrapper.setServletClass(cls.getName());
														wrapper.setServlet(servlet);
														sc.addChild(wrapper);
														for (String mapping : webServlet.urlPatterns())
														{
															wrapper.addMapping(mapping);
														}
														for (String mapping : webServlet.value())
														{
															wrapper.addMapping(mapping);
														}
														for (WebInitParam param : webServlet.initParams())
														{
															wrapper.addInitParameter(param.name(), param.value());
														}
													}
													catch (Exception e)
													{
														e.printStackTrace();
													}
												}
											}
										}

									}
									sc.filterStart();
								}
							}
							catch (Throwable e1)
							{
								e1.printStackTrace();
								throw new RuntimeException(e1);
							}
						}
					}
				});
			}
		}
		catalina.start();
		Activator.getActivator().getStartedListeners().forEach(listener -> listener.started());
		System.setProperty("svy.tomcat.started", "true");
	}

	/**
	 * Registers the context params, filters, filter mappings, servlets and servlet mappings of the META-INF/web-fragment.xml of the given bundle
	 * in the given (already started) context, in document order. The classes are loaded through the bundle.
	 * A filter or servlet whose name is already registered in the context (for example by an old main web.xml) with the same class gets the instance
	 * loaded through the bundle (unless it already has an instance); the existing mappings are kept, a servlet also gets the fragment mappings that are not
	 * mapped yet, a filter gets no extra mappings. When the class differs the fragment entry is skipped with a warning.
	 * Listeners are not supported and load-on-startup is not acted on.
	 */
	private static void registerWebFragment(StandardContext sc, Bundle bundle)
	{
		URL url = bundle.getEntry(WEB_FRAGMENT_PATH);
		if (url == null) return;

		WebXml webXml = new WebXml();
		try
		{
			WebXmlParser parser = new WebXmlParser(false, false, true);
			if (!parser.parseWebXml(url, webXml, true))
			{
				System.err.println("Tomcat: failed to parse " + WEB_FRAGMENT_PATH + " of bundle " + bundle.getSymbolicName());
				return;
			}
		}
		catch (Exception e)
		{
			System.err.println("Tomcat: failed to parse " + WEB_FRAGMENT_PATH + " of bundle " + bundle.getSymbolicName() + ": " + e.getMessage());
			return;
		}

		for (Entry<String, String> param : webXml.getContextParams().entrySet())
		{
			try
			{
				sc.addParameter(param.getKey(), param.getValue());
			}
			catch (Exception e)
			{
				System.err.println(
					"Tomcat: failed to add context param '" + param.getKey() + "' of the web fragment of bundle " + bundle.getSymbolicName() + ": " + e);
			}
		}

		Log log = LogFactory.getLog(TomcatStartStop.class);
		Set<String> addedFilters = new HashSet<>();
		for (FilterDef filterDef : webXml.getFilters().values())
		{
			String name = filterDef.getFilterName();
			FilterDef existingFilterDef = sc.findFilterDef(name);
			if (existingFilterDef != null)
			{
				if (filterDef.getFilterClass() != null && filterDef.getFilterClass().equals(existingFilterDef.getFilterClass()))
				{
					// same filter (for example from an old main web.xml): give it the instance loaded through the bundle, the main web.xml mappings win
					if (existingFilterDef.getFilter() == null)
					{
						try
						{
							Class< ? > cls = bundle.loadClass(filterDef.getFilterClass());
							existingFilterDef.setFilter((Filter)cls.getDeclaredConstructor().newInstance());
						}
						catch (Exception e)
						{
							System.err.println(
								"Tomcat: failed to load filter '" + name + "' of the web fragment of bundle " + bundle.getSymbolicName() + ": " + e);
							e.printStackTrace();
							continue;
						}
					}
					if (log.isDebugEnabled())
					{
						log.debug("Filter '" + name + "' of the web fragment of bundle " + bundle.getSymbolicName() +
							" is already registered with the same class in context '" + sc.getPath() +
							"', the existing registration uses the bundle loaded filter");
					}
				}
				else
				{
					System.err.println("Tomcat: filter '" + name + "' of the web fragment of bundle " + bundle.getSymbolicName() +
						" is skipped, a filter with that name and another class is already registered in context '" + sc.getPath() + "'");
				}
				continue;
			}
			try
			{
				Class< ? > cls = bundle.loadClass(filterDef.getFilterClass());
				Filter filter = (Filter)cls.getDeclaredConstructor().newInstance();
				filterDef.setFilter(filter);
				sc.addFilterDef(filterDef);
				addedFilters.add(name);
			}
			catch (Exception e)
			{
				System.err.println("Tomcat: failed to register filter '" + name + "' of the web fragment of bundle " + bundle.getSymbolicName() + ": " + e);
				e.printStackTrace();
			}
		}
		for (FilterMap filterMap : webXml.getFilterMappings())
		{
			if (addedFilters.contains(filterMap.getFilterName()))
			{
				try
				{
					sc.addFilterMap(filterMap);
				}
				catch (Exception e)
				{
					System.err.println("Tomcat: failed to map filter '" + filterMap.getFilterName() + "' of the web fragment of bundle " +
						bundle.getSymbolicName() + ": " + e);
				}
			}
		}

		Set<String> addedServlets = new HashSet<>();
		Set<String> adoptedServlets = new HashSet<>();
		for (ServletDef servletDef : webXml.getServlets().values())
		{
			String name = servletDef.getServletName();
			Container existingChild = sc.findChild(name);
			if (existingChild != null)
			{
				if (existingChild instanceof Wrapper existingWrapper && servletDef.getServletClass() != null &&
					servletDef.getServletClass().equals(existingWrapper.getServletClass()))
				{
					// same servlet (for example from an old main web.xml): give it the instance loaded through the bundle, keep its mappings
					if (existingWrapper.getServlet() == null)
					{
						try
						{
							Class< ? > cls = bundle.loadClass(servletDef.getServletClass());
							existingWrapper.setServlet((Servlet)cls.getDeclaredConstructor().newInstance());
						}
						catch (Exception e)
						{
							System.err.println(
								"Tomcat: failed to load servlet '" + name + "' of the web fragment of bundle " + bundle.getSymbolicName() + ": " + e);
							e.printStackTrace();
							continue;
						}
					}
					adoptedServlets.add(name);
					if (log.isDebugEnabled())
					{
						log.debug("Servlet '" + name + "' of the web fragment of bundle " + bundle.getSymbolicName() +
							" is already registered with the same class in context '" + sc.getPath() +
							"', the existing registration uses the bundle loaded servlet");
					}
				}
				else
				{
					System.err.println("Tomcat: servlet '" + name + "' of the web fragment of bundle " + bundle.getSymbolicName() +
						" is skipped, a servlet with that name and another class is already registered in context '" + sc.getPath() + "'");
				}
				continue;
			}
			try
			{
				Class< ? > cls = bundle.loadClass(servletDef.getServletClass());
				Servlet servlet = (Servlet)cls.getDeclaredConstructor().newInstance();
				Wrapper wrapper = sc.createWrapper();
				wrapper.setName(name);
				wrapper.setServletClass(cls.getName());
				wrapper.setServlet(servlet);
				for (Entry<String, String> param : servletDef.getParameterMap().entrySet())
				{
					wrapper.addInitParameter(param.getKey(), param.getValue());
				}
				if (servletDef.getAsyncSupported() != null)
				{
					wrapper.setAsyncSupported(servletDef.getAsyncSupported().booleanValue());
				}
				sc.addChild(wrapper);
				addedServlets.add(name);
			}
			catch (Exception e)
			{
				System.err.println("Tomcat: failed to register servlet '" + name + "' of the web fragment of bundle " + bundle.getSymbolicName() + ": " + e);
				e.printStackTrace();
			}
		}
		for (Entry<String, String> mapping : webXml.getServletMappings().entrySet())
		{
			if (addedServlets.contains(mapping.getValue()) || (adoptedServlets.contains(mapping.getValue()) && sc.findServletMapping(mapping.getKey()) == null))
			{
				try
				{
					sc.addServletMappingDecoded(mapping.getKey(), mapping.getValue());
				}
				catch (Exception e)
				{
					System.err
						.println("Tomcat: failed to map servlet '" + mapping.getValue() + "' on '" + mapping.getKey() + "' of the web fragment of bundle " +
							bundle.getSymbolicName() + ": " + e);
				}
			}
		}

		if (!webXml.getListeners().isEmpty())
		{
			if (log.isDebugEnabled())
			{
				log.debug("Listeners " + webXml.getListeners() + " of the web fragment of bundle " + bundle.getSymbolicName() + " are not registered");
			}
		}
	}

	public static void stop()
	{
		try
		{
			if (catalina != null) catalina.stop();
		}
		catch (Throwable ex)
		{
			//fail silently
		}
	}
}
