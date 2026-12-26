import { definePageModule, startAgent } from '@moksha/page';

// Authentication belongs to the visible website. No reader observes its form.
startAgent(definePageModule({ readers: {} }));
