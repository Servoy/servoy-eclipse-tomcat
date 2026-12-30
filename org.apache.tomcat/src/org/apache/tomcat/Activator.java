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

package org.apache.tomcat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.tomcat.starter.IBundlesProvider;
import org.apache.tomcat.starter.IServicesProvider;
import org.apache.tomcat.starter.ITomcatStartedListener;
import org.apache.tomcat.starter.ServletInstance;
import org.apache.tomcat.starter.TomcatStartStop;
import org.eclipse.core.runtime.IExtension;
import org.eclipse.core.runtime.IExtensionPoint;
import org.eclipse.core.runtime.IExtensionRegistry;
import org.eclipse.core.runtime.Platform;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;

/**
 * Activator to bring tomcat up.
 * @author jcompagner
 */
public class Activator implements BundleActivator
{
	private static Activator self;

	private final Set<IServicesProvider> serviceProviders = new HashSet<IServicesProvider>();
	private final Set<ITomcatStartedListener> startedListeners = new HashSet<ITomcatStartedListener>();
	private final List<IBundlesProvider> bundlesProviders = new ArrayList<IBundlesProvider>();
	private BundleContext context;

	public static Activator getActivator()
	{
		return self;
	}

	public BundleContext getContext()
	{
		return context;
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see org.osgi.framework.BundleActivator#start(org.osgi.framework.BundleContext)
	 */
	public void start(BundleContext bundleContext) throws Exception
	{
		self = this;
		context = bundleContext;

		IExtensionRegistry reg = Platform.getExtensionRegistry();
		IExtensionPoint ep = reg.getExtensionPoint(IServicesProvider.EXTENSION_ID);
		IExtension[] extensions = ep.getExtensions();
		if (extensions != null && extensions.length > 0)
		{
			for (IExtension extension : extensions)
			{
				try
				{
					IServicesProvider provider = (IServicesProvider)extension.getConfigurationElements()[0].createExecutableExtension("class");
					provider.registerServices();
					serviceProviders.add(provider);
				}
				catch (Exception e)
				{
					System.err.println("Tomcat: failed to load service provider from " + extension.getContributor().getName() + ": " + e.getMessage());
				}
			}
		}

		ep = reg.getExtensionPoint(ITomcatStartedListener.EXTENSION_ID);
		extensions = ep.getExtensions();
		if (extensions != null && extensions.length > 0)
		{
			for (IExtension extension : extensions)
			{
				try
				{
					ITomcatStartedListener startedListener = (ITomcatStartedListener)extension.getConfigurationElements()[0].createExecutableExtension("class");
					startedListeners.add(startedListener);
				}
				catch (Exception e)
				{
					System.err.println("Tomcat: failed to load started listener from " + extension.getContributor().getName() + ": " + e.getMessage());
				}
			}
		}

		ep = reg.getExtensionPoint(IBundlesProvider.EXTENSION_ID);
		extensions = ep != null ? ep.getExtensions() : null;
		if (extensions != null && extensions.length > 0)
		{
			for (IExtension extension : extensions)
			{
				try
				{
					IBundlesProvider provider = (IBundlesProvider)extension.getConfigurationElements()[0].createExecutableExtension("class");
					bundlesProviders.add(provider);
				}
				catch (Exception e)
				{
					System.err.println("Tomcat: failed to load bundles provider from " + extension.getContributor().getName() + ": " + e.getMessage());
				}
			}
		}
	}

	/**
	 * The bundles whose META-INF/web-fragment.xml must be read for the given context, in absolute-ordering order.
	 * The results of the providers are concatenated in extension registry order; a bundle that is returned more than once is kept at its first position.
	 *
	 * @param ctx the context path that is being configured ("" for ROOT)
	 * @return the bundles, never null
	 */
	public List<Bundle> getAbsoluteOrderingBundles(String ctx)
	{
		Set<Bundle> bundles = new LinkedHashSet<Bundle>();
		for (IBundlesProvider bundlesProvider : bundlesProviders)
		{
			try
			{
				List<Bundle> providerBundles = bundlesProvider.getAbsoluteOrderingBundles(ctx);
				if (providerBundles != null)
				{
					for (Bundle bundle : providerBundles)
					{
						if (bundle != null) bundles.add(bundle);
					}
				}
			}
			catch (Exception e)
			{
				System.err.println("Tomcat: failed to get absolute ordering bundles from " + bundlesProvider.getClass().getName() + ": " + e.getMessage());
			}
		}
		return new ArrayList<Bundle>(bundles);
	}

	public Set<Class< ? >> getAnnotatedClasses(String ctx)
	{
		Set<Class< ? >> classes = new HashSet<Class< ? >>();
		for (IServicesProvider serviceProvider : serviceProviders)
		{
			try
			{
				Set<Class< ? >> annotatedClasses = serviceProvider.getAnnotatedClasses(ctx);
				if (annotatedClasses != null) classes.addAll(annotatedClasses);
			}
			catch (Exception e)
			{
				System.err.println("Tomcat: failed to get annotated classes from " + serviceProvider.getClass().getName() + ": " + e.getMessage());
			}
		}
		return classes;
	}

	/**
	 * @param contextPath
	 */
	public Set<ServletInstance> getServletInstances(String ctx)
	{
		Set<ServletInstance> instances = new HashSet<ServletInstance>();
		for (IServicesProvider serviceProvider : serviceProviders)
		{
			try
			{
				Set<ServletInstance> spInstances = serviceProvider.getServletInstances(ctx);
				if (spInstances != null) instances.addAll(spInstances);
			}
			catch (Exception e)
			{
				System.err.println("Tomcat: failed to get servlet instances from " + serviceProvider.getClass().getName() + ": " + e.getMessage());
			}
		}
		return instances;
	}

	/**
	 * @return the startedListeners
	 */
	public Set<ITomcatStartedListener> getStartedListeners()
	{
		return Collections.unmodifiableSet(startedListeners);
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see org.osgi.framework.BundleActivator#stop(org.osgi.framework.BundleContext)
	 */
	public void stop(BundleContext bundleContext) throws Exception
	{
		TomcatStartStop.stop();
		context = null;
		self = null;
	}

}
